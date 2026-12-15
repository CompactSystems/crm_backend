package com.compact.crm.service;

import com.compact.crm.dto.response.AmcOpportunityListResponse;
import com.compact.crm.dto.response.AmcOpportunityResponse;
import com.compact.crm.dto.response.WhatsAppMessagesConfigResponse;
import com.compact.crm.entity.Employee;
import com.compact.crm.entity.Lead;
import com.compact.crm.entity.Opportunity;
import com.compact.crm.entity.OpportunityProduct;
import com.compact.crm.repository.EmployeeRepository;
import com.compact.crm.repository.OpportunityRepository;
import com.compact.crm.security.AccessControlService;
import com.compact.crm.security.CurrentUserService;
import com.compact.crm.specification.OpportunitySpecifications;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.compact.crm.security.AccessControlService.WHATSAPP_SEND;

// AMC reminders on the WhatsApp Messages page read the AMC Opportunities - the
// Opportunities assigned to one designated employee ("hyd amc - support") - from
// the CRM itself; there is no second copy of that data.
//
// This is the ONE deliberate access addition: the normal Opportunity API is
// scoped to the caller's own/team records, so an ordinary employee could never
// see the AMC employee's Opportunities there. This service shows them to anyone
// holding WHATSAPP_SEND, but
//   - read-only, and only Opportunities assigned to the source employee (the
//     filter is applied here, on the server, never taken from the request);
//   - only the small AmcOpportunityResponse projection, not the entity;
//   - OPPORTUNITY_VIEW scope is untouched.
// Whether a number may then be messaged is decided afterwards, exactly as for an
// uploaded spreadsheet (opt-out lookup in the browser flow).
//
// The source employee is identified by crm.amc.source-employee-id when set
// (stable), otherwise by crm.amc.source-employee-name (default "Hyd AMC
// Support"; matched ignoring case, and refused if it matches more than one).
@Service
@RequiredArgsConstructor
public class AmcOpportunityService {

    public static final int MAX_PAGE_SIZE = 100;
    public static final int MAX_LOOKUP_IDS = 200;
    private static final int MAX_SEARCH_LENGTH = 100;

    private final OpportunityRepository opportunityRepository;
    private final EmployeeRepository employeeRepository;
    private final AccessControlService accessControlService;
    private final CurrentUserService currentUserService;

    @Value("${crm.amc.source-employee-name:hyd amc - support}")
    private String sourceName = "hyd amc - support";

    @Value("${crm.amc.source-employee-id:}")
    private String sourceId = "";

    @Value("${crm.whatsapp.survey-url:}")
    private String surveyUrl = "";

    // ------------------------------------------------------------ config

    @Transactional(readOnly = true)
    public WhatsAppMessagesConfigResponse config() {

        requireSender();

        String configured = surveyUrl == null ? "" : surveyUrl.strip();

        if (configured.isEmpty()) {
            return new WhatsAppMessagesConfigResponse("", null, displayName());
        }

        return SurveyUrlValidator.problem(configured)
                .map(problem -> new WhatsAppMessagesConfigResponse("", problem, displayName()))
                .orElseGet(() -> new WhatsAppMessagesConfigResponse(configured, null, displayName()));
    }

    // ------------------------------------------------------------ list / lookup

    @Transactional(readOnly = true)
    public AmcOpportunityListResponse search(String search, int page, int size) {

        requireSender();

        Resolved source = resolveSource();

        if (source.employee() == null) {
            return unavailable(source.problem(), page, size);
        }

        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        int safePage = Math.max(page, 0);
        String term = search == null ? "" : search.strip();

        if (term.length() > MAX_SEARCH_LENGTH) {
            throw new IllegalArgumentException("Search text is too long.");
        }

        Specification<Opportunity> spec = Specification.allOf(
                OpportunitySpecifications.ownerIn(List.of(source.employee().getId())),
                matching(term));

        // id as the tie-breaker so paging is stable
        Page<Opportunity> found = opportunityRepository.findAll(spec,
                PageRequest.of(safePage, safeSize, Sort.by(Sort.Order.desc("updatedAt"), Sort.Order.asc("id"))));

        return new AmcOpportunityListResponse(true, source.employee().getName(), null,
                project(found.getContent()), List.of(),
                found.getNumber(), found.getSize(), found.getTotalElements(), found.getTotalPages());
    }

    // The current state of the Opportunities an employee picked. An id that is
    // not (or no longer) an AMC Opportunity of the source employee comes back in
    // missingIds, without saying whether it was deleted, reassigned or someone
    // else's - the caller gets no way to probe other employees' records.
    @Transactional(readOnly = true)
    public AmcOpportunityListResponse lookup(List<Long> ids) {

        requireSender();

        if (ids == null || ids.isEmpty()) {
            throw new IllegalArgumentException("Select at least one AMC Opportunity.");
        }

        if (ids.size() > MAX_LOOKUP_IDS) {
            throw new IllegalArgumentException("At most " + MAX_LOOKUP_IDS + " AMC Opportunities can be loaded at once.");
        }

        if (ids.stream().anyMatch(id -> id == null || id <= 0)) {
            throw new IllegalArgumentException("Every selection must be an Opportunity id.");
        }

        Resolved source = resolveSource();

        if (source.employee() == null) {
            return unavailable(source.problem(), 0, ids.size());
        }

        List<Long> wanted = new ArrayList<>(new LinkedHashSet<>(ids));

        List<Opportunity> found = opportunityRepository.findAll(Specification.allOf(
                OpportunitySpecifications.ownerIn(List.of(source.employee().getId())),
                OpportunitySpecifications.hasIds(wanted)));

        Set<Long> foundIds = found.stream().map(Opportunity::getId).collect(Collectors.toSet());
        Map<Long, Opportunity> byId = found.stream().collect(Collectors.toMap(Opportunity::getId, Function.identity()));

        // in the order they were asked for
        List<Opportunity> ordered = wanted.stream().filter(byId::containsKey).map(byId::get).toList();
        List<Long> missing = wanted.stream().filter(id -> !foundIds.contains(id)).toList();

        return new AmcOpportunityListResponse(true, source.employee().getName(), null,
                project(ordered), missing, 0, Math.max(wanted.size(), 1), ordered.size(), 1);
    }

    // ------------------------------------------------------------ internals

    private void requireSender() {
        accessControlService.requirePermission(currentUserService.getCurrentEmployee(), WHATSAPP_SEND);
    }

    private String displayName() {
        return sourceName == null || sourceName.isBlank() ? "" : sourceName.strip();
    }

    private record Resolved(Employee employee, String problem) {
    }

    Resolved resolveSource() {

        String idText = sourceId == null ? "" : sourceId.strip();

        if (!idText.isEmpty()) {

            long id;

            try {
                id = Long.parseLong(idText);
            } catch (NumberFormatException e) {
                return new Resolved(null, "The configured AMC source employee id is not a number.");
            }

            return employeeRepository.findById(id)
                    .map(e -> new Resolved(e, null))
                    .orElseGet(() -> new Resolved(null, "The configured AMC source employee id does not exist."));
        }

        String name = displayName();

        if (name.isEmpty()) {
            return new Resolved(null, "No AMC source employee is configured.");
        }

        // Employee.name is free text, so compare the way a person reads it: case,
        // surrounding spaces and runs of spaces do not matter. Nothing else is
        // normalised (a different dash or word is a different employee).
        String wanted = normalizeName(name);

        List<Employee> matches = employeeRepository.findAll().stream()
                .filter(e -> e.getName() != null && normalizeName(e.getName()).equals(wanted))
                .toList();

        if (matches.isEmpty()) {
            return new Resolved(null, "No employee named \"" + name + "\" exists in the CRM.");
        }

        if (matches.size() > 1) {
            return new Resolved(null, "More than one employee is named \"" + name
                    + "\". Set crm.amc.source-employee-id to the right employee's id.");
        }

        return new Resolved(matches.get(0), null);
    }

    static String normalizeName(String name) {
        return name == null ? "" : name.strip().replaceAll("\\s+", " ").toLowerCase(java.util.Locale.ROOT);
    }

    private AmcOpportunityListResponse unavailable(String problem, int page, int size) {
        return new AmcOpportunityListResponse(false, displayName(), problem, List.of(), List.of(),
                Math.max(page, 0), Math.max(size, 1), 0, 0);
    }

    // Free text over company, contact, phone, email, title and product names.
    // LEFT joins throughout, so an Opportunity with no Lead is still found.
    private static Specification<Opportunity> matching(String term) {

        if (term.isEmpty()) {
            return null;
        }

        String like = "%" + term.toLowerCase().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";

        return (root, query, cb) -> {

            var lead = root.join("lead", JoinType.LEFT);

            // exists(select 1 from OpportunityProduct where opportunity = root and product name like ...)
            var sub = query.subquery(Long.class);
            var op = sub.from(OpportunityProduct.class);
            sub.select(op.get("id")).where(
                    cb.equal(op.get("opportunity"), root),
                    cb.like(cb.lower(op.join("product", JoinType.LEFT).get("name")), like, '\\'));

            List<Predicate> any = new ArrayList<>();

            for (var path : List.of(
                    root.<String>get("title"), root.<String>get("contactPerson"),
                    root.<String>get("contactPhone"), root.<String>get("contactEmail"),
                    lead.<String>get("companyName"))) {
                any.add(cb.like(cb.lower(path), like, '\\'));
            }

            any.add(cb.exists(sub));

            // "98765 43210" / "+91 98765-43210" find 9876543210 however the
            // number was typed into the CRM: compare with spaces, dashes,
            // dots, brackets and "+" removed on both sides.
            String digits = term.replaceAll("[\\s().+-]", "");

            if (digits.length() >= 3 && digits.chars().allMatch(Character::isDigit)) {

                var phone = cb.lower(root.<String>get("contactPhone"));

                for (String junk : new String[]{" ", "-", ".", "(", ")", "+"}) {
                    phone = cb.function("replace", String.class, phone, cb.literal(junk), cb.literal(""));
                }

                any.add(cb.like(phone, "%" + digits + "%"));
            }

            return cb.or(any.toArray(new Predicate[0]));
        };
    }

    private List<AmcOpportunityResponse> project(List<Opportunity> opportunities) {

        if (opportunities.isEmpty()) {
            return List.of();
        }

        // products for the whole page in one query, same as the Opportunity export
        List<Long> ids = opportunities.stream().map(Opportunity::getId).toList();
        Map<Long, Opportunity> withProducts = opportunityRepository.fetchProducts(ids).stream()
                .collect(Collectors.toMap(Opportunity::getId, Function.identity(), (a, b) -> a));

        return opportunities.stream().map(o -> {

            Opportunity full = withProducts.getOrDefault(o.getId(), o);
            Lead lead = o.getLead();

            List<String> products = full.getOpportunityProducts().stream()
                    .map(OpportunityProduct::getProduct)
                    .filter(p -> p != null && p.getName() != null && !p.getName().isBlank())
                    .map(p -> p.getName().strip())
                    .distinct()
                    .toList();

            return new AmcOpportunityResponse(
                    o.getId(),
                    o.getTitle(),
                    lead == null ? null : lead.getCompanyName(),
                    o.getContactPerson(),
                    o.getContactPhone(),
                    o.getContactEmail(),
                    lead == null ? null : lead.getAmcFromDate(),
                    lead == null ? null : lead.getAmcToDate(),
                    products,
                    o.getSalesStage() == null ? null : o.getSalesStage().getName());
        }).toList();
    }
}
