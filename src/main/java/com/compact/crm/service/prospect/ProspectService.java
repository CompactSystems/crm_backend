package com.compact.crm.service.prospect;

import com.compact.crm.dto.request.ProspectActivityRequest;
import com.compact.crm.dto.request.ProspectUpdateRequest;
import com.compact.crm.dto.response.BulkOperationResult;
import com.compact.crm.dto.response.ProspectImportViews;
import com.compact.crm.dto.response.ProspectViews.*;
import com.compact.crm.dto.search.ProspectSearchCriteria;
import com.compact.crm.entity.Employee;
import com.compact.crm.entity.Lead;
import com.compact.crm.entity.Prospect;
import com.compact.crm.entity.ProspectActivity;
import com.compact.crm.entity.ProspectImportBatch;
import com.compact.crm.enums.ActivityAction;
import com.compact.crm.enums.ActivityModule;
import com.compact.crm.enums.OutreachChannel;
import com.compact.crm.enums.ProspectActivityType;
import com.compact.crm.enums.ProspectStatus;
import com.compact.crm.exception.ProspectConflictException;
import com.compact.crm.exception.ResourceNotFoundException;
import com.compact.crm.repository.EmployeeRepository;
import com.compact.crm.repository.ProspectActivityRepository;
import com.compact.crm.repository.ProspectImportBatchRepository;
import com.compact.crm.repository.ProspectRepository;
import com.compact.crm.security.CurrentUserService;
import com.compact.crm.service.ActivityLogService;
import com.compact.crm.specification.ProspectSpecifications;
import com.compact.crm.specification.SpecificationUtil;
import com.compact.crm.util.BusinessClock;
import com.compact.crm.util.SortWhitelist;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

// Prospect listing, details, edits, history, assignment, export and summary.
// ADMIN and EMPLOYEE only (SecurityConfig and controller.ProspectController); there is no
// per-record scope. Nothing here touches follow-ups.
@Service
@RequiredArgsConstructor
public class ProspectService {

    private static final Map<String, String> SORT_FIELDS = Map.of(
            "name", "fullName",
            "jobTitle", "jobTitle",
            "company", "companyName",
            "email", "email",
            "status", "outreachStatus",
            "assignedEmployee", "assignedEmployee.name",
            "lastContacted", "lastContactedAt",
            "createdDate", "createdAt"
    );

    static final int EXPORT_MAX_ROWS = 20_000;
    private static final int MAX_PAGE_SIZE = 200;

    private final ProspectRepository prospectRepository;
    private final ProspectActivityRepository activityRepository;
    private final ProspectImportBatchRepository batchRepository;
    private final EmployeeRepository employeeRepository;
    private final CurrentUserService currentUserService;
    private final ProspectCandidateLoader candidateLoader;
    private final ActivityLogService activityLogService;

    private static Sort sort(String sortBy, String sortDir) {
        Sort primary = SortWhitelist.resolve(sortBy,
                sortBy == null ? "desc" : sortDir, SORT_FIELDS, "createdDate");
        // a stable order between pages when many rows share a value
        return primary.and(Sort.by(Sort.Direction.DESC, "id"));
    }

    @Transactional(readOnly = true)
    public Page<Row> search(ProspectSearchCriteria criteria, int page, int size, String sortBy, String sortDir) {
        return prospectRepository.findAll(ProspectSpecifications.matching(criteria),
                        PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), MAX_PAGE_SIZE),
                                sort(sortBy, sortDir)))
                .map(ProspectService::row);
    }

    static Row row(Prospect p) {
        Employee assignee = p.getAssignedEmployee();
        return new Row(p.getId(), p.getFullName(), p.getJobTitle(), p.getCompanyName(), p.getEmail(),
                p.getEmailStatus(), p.getWorkPhone() != null ? p.getWorkPhone() : p.getMobilePhone(),
                p.getLinkedinUrl(), p.getOutreachStatus().name(), p.isConverted(),
                p.getConvertedLead() == null ? null : p.getConvertedLead().getId(),
                assignee == null ? null : assignee.getId(), assignee == null ? null : assignee.getName(),
                p.getLastContactedAt(), p.getNextAction(), p.getSeniority(), p.getDepartment(), p.getCity(),
                p.getState(), p.getCountry(), p.getIndustry(), p.getProvider(), p.getCreatedAt());
    }

    // ---- details ----------------------------------------------------------------

    @Transactional(readOnly = true)
    public Detail detail(Long id) {
        return detailOf(prospectRepository.findById(id).orElseThrow(ProspectService::notFound));
    }

    private static ResourceNotFoundException notFound() {
        return new ResourceNotFoundException("Prospect not found");
    }

    private Detail detailOf(Prospect p) {

        Map<String, String> fields = new LinkedHashMap<>();
        for (ProspectField f : ProspectField.values()) {
            fields.put(f.key(), f.read(p));
        }

        ProspectImportBatch batch = p.getImportBatch();
        Provenance provenance = new Provenance(p.getProvider(),
                batch == null ? null : batch.getId(), batch == null ? null : batch.getFileName(),
                batch == null ? null : batch.getCreatedAt(), batch == null ? null : batch.getImportedByName(),
                p.getSourceOwner(), sourceColumns(p.getSourceData()));

        Conversion conversion = null;
        if (p.isConverted()) {
            Lead lead = p.getConvertedLead();
            conversion = new Conversion(p.getConvertedAt(),
                    p.getConvertedBy() == null ? null : p.getConvertedBy().getName(),
                    lead == null ? null : lead.getId(), lead == null ? null : lead.getCompanyName());
        }

        List<Activity> activities = activityRepository.findByProspect_IdOrderByOccurredAtDescIdDesc(p.getId())
                .stream()
                .map(a -> new Activity(a.getId(), a.getActivityType().name(),
                        a.getChannel() == null ? null : a.getChannel().name(), a.getDetails(), a.getOccurredAt(),
                        a.getEmployeeName()))
                .toList();

        return new Detail(row(p), p.getVersion(), fields, p.getUpdatedAt(), provenance, conversion, activities,
                relatedRecords(p));
    }

    // Other CRM records that look like this person (never this prospect itself,
    // nor the Lead it became).
    private List<ProspectImportViews.MatchView> relatedRecords(Prospect p) {

        ProspectMatcher.Contact self = ProspectMatcher.Contact.of(ProspectMatcher.Source.PROSPECT, p.getId(), p);
        Long ownLead = p.getConvertedLead() == null ? null : p.getConvertedLead().getId();

        ProspectMatcher.Index index = new ProspectMatcher.Index();
        candidateLoader.prospects(List.of(self)).stream()
                .filter(c -> c.id() != p.getId())
                .forEach(index::add);
        candidateLoader.crm(List.of(self)).stream()
                .filter(c -> !(c.source() == ProspectMatcher.Source.LEAD && ownLead != null && c.id() == ownLead))
                .forEach(index::add);

        return index.matches(self).stream()
                .limit(10)
                .map(m -> new ProspectImportViews.MatchView(m.with().source().name(), m.with().id(),
                        m.level().name(), m.reason(), m.with().name(), m.with().company(), m.with().email(),
                        m.with().jobTitle()))
                .toList();
    }

    private static Map<String, String> sourceColumns(String json) {
        if (json == null) {
            return Map.of();
        }
        try {
            return new ObjectMapper().readValue(json, new TypeReference<LinkedHashMap<String, String>>() {
            });
        } catch (JsonProcessingException e) {
            return Map.of();
        }
    }

    // ---- edits ------------------------------------------------------------------

    @Transactional
    public Detail update(Long id, ProspectUpdateRequest request) {

        Prospect p = prospectRepository.findLockedById(id).orElseThrow(ProspectService::notFound);
        requireNotConverted(p);

        if (!Objects.equals(request.getVersion(), p.getVersion())) {
            throw new ProspectConflictException(ProspectConflictException.STALE,
                    "This prospect was changed by someone else. Reload it and apply your edit again.");
        }

        List<String> changed = applyFields(p, request.getFields());

        if (request.getNextAction() != null) {
            String next = blankToNull(request.getNextAction());
            if (!Objects.equals(next, p.getNextAction())) {
                p.setNextAction(next);
                changed.add("Next action");
            }
        }

        Employee admin = currentUserService.getCurrentEmployee();

        if (!changed.isEmpty()) {
            record(p, admin, ProspectActivityType.EDIT, null, "Edited: " + String.join(", ", changed),
                    BusinessClock.now());
        }

        changeStatus(p, admin, request.getOutreachStatus());

        if (request.isUnassign()) {
            if (request.getAssignedEmployeeId() != null) {
                throw new IllegalArgumentException("Choose an assigned employee or unassign, not both.");
            }
            unassign(p, admin);
        } else if (request.getAssignedEmployeeId() != null) {
            assign(p, admin, employee(request.getAssignedEmployeeId()));
        }

        prospectRepository.saveAndFlush(p);

        return detailOf(p);
    }

    // Returns the labels of what changed. Validated as a whole before the
    // transaction can commit.
    private static List<String> applyFields(Prospect p, Map<String, String> fields) {

        List<String> changed = new ArrayList<>();

        if (fields == null) {
            return changed;
        }

        String previousEmailKey = ProspectNormalizer.email(p.getEmail());
        String previousEmailStatus = p.getEmailStatus();

        fields.forEach((key, raw) -> {

            if (raw == null) {
                return;
            }

            ProspectField field = ProspectField.byKey(key);
            String value = blankToNull(raw);

            if (Objects.equals(value, field.read(p))) {
                return;
            }

            if (value != null && value.length() > field.maxLength()) {
                throw new IllegalArgumentException(
                        field.label() + " can be at most " + field.maxLength() + " characters.");
            }

            if (value != null && (field == ProspectField.EMAIL || field == ProspectField.SECONDARY_EMAIL)
                    && !ProspectNormalizer.isValidEmail(value)) {
                throw new IllegalArgumentException(field.label() + " is not a valid email address.");
            }

            field.apply(p, value);
            changed.add(field.label());
        });

        // The verification status describes the address it came with, so it does
        // not carry over to another address - unless this edit supplies a
        // different status for the new one.
        if (changed.contains(ProspectField.EMAIL.label())
                && !Objects.equals(previousEmailKey, ProspectNormalizer.email(p.getEmail()))
                && previousEmailStatus != null
                && previousEmailStatus.equals(p.getEmailStatus())) {
            p.setEmailStatus(null);
            changed.add("Email status \"" + previousEmailStatus + "\" cleared because the email changed");
        }

        if (!changed.isEmpty()) {
            if (ProspectNormalizer.name(p.getFullName()) == null) {
                throw new IllegalArgumentException("A prospect needs a full name.");
            }
            if (p.getCompanyName() == null && p.getEmail() == null && p.getLinkedinUrl() == null) {
                throw new IllegalArgumentException(
                        "A prospect needs a company name, an email address or a LinkedIn profile.");
            }
        }

        return changed;
    }

    private void changeStatus(Prospect p, Employee admin, ProspectStatus next) {

        if (next == null || next == p.getOutreachStatus()) {
            return;
        }

        // "Uncontacted" only to correct a mistake: not once outreach is logged
        if (next == ProspectStatus.UNCONTACTED && (p.getLastContactedAt() != null
                || activityRepository.existsByProspect_IdAndActivityType(p.getId(), ProspectActivityType.OUTREACH))) {
            throw new IllegalArgumentException(
                    "This prospect has logged outreach, so it cannot go back to Uncontacted.");
        }

        record(p, admin, ProspectActivityType.STATUS_CHANGE, null,
                "Status: " + label(p.getOutreachStatus()) + " to " + label(next), BusinessClock.now());
        p.setOutreachStatus(next);
    }

    private static String label(ProspectStatus s) {
        return s.name().replace('_', ' ');
    }

    private boolean assign(Prospect p, Employee admin, Employee assignee) {

        Employee current = p.getAssignedEmployee();

        if (current != null && current.getId().equals(assignee.getId())) {
            return false;
        }

        record(p, admin, ProspectActivityType.ASSIGNMENT, null,
                "Assigned to " + assignee.getName() + (current == null ? "" : " (was " + current.getName() + ")"),
                BusinessClock.now());
        p.setAssignedEmployee(assignee);

        return true;
    }

    private void unassign(Prospect p, Employee admin) {

        Employee current = p.getAssignedEmployee();

        if (current != null) {
            record(p, admin, ProspectActivityType.ASSIGNMENT, null,
                    "Unassigned (was " + current.getName() + ")", BusinessClock.now());
            p.setAssignedEmployee(null);
        }
    }

    private Employee employee(Long id) {
        return employeeRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Employee not found"));
    }

    private static void requireNotConverted(Prospect p) {
        if (p.isConverted()) {
            throw new ProspectConflictException(ProspectConflictException.CONVERTED,
                    "This prospect has been converted to a Lead and can no longer be changed. Continue on the Lead.");
        }
    }

    // ---- notes and outreach -------------------------------------------------------

    @Transactional
    public Detail addActivity(Long id, ProspectActivityRequest request) {

        Prospect p = prospectRepository.findLockedById(id).orElseThrow(ProspectService::notFound);
        Employee admin = currentUserService.getCurrentEmployee();
        LocalDateTime now = BusinessClock.now();

        if (request.getType() == ProspectActivityType.NOTE) {

            if (request.getOutreachStatus() != null) {
                requireNotConverted(p);
            }
            record(p, admin, ProspectActivityType.NOTE, null, request.getDetails().trim(), now);
            changeStatus(p, admin, request.getOutreachStatus());

        } else if (request.getType() == ProspectActivityType.OUTREACH) {

            requireNotConverted(p);

            OutreachChannel channel = request.getChannel();
            if (channel == null) {
                throw new IllegalArgumentException("Choose how the prospect was contacted.");
            }

            LocalDateTime when = request.getOccurredAt() != null ? request.getOccurredAt() : now;
            if (when.isAfter(now.plusMinutes(5))) {
                throw new IllegalArgumentException("Outreach cannot be dated in the future.");
            }

            ProspectStatus next = request.getOutreachStatus() != null ? request.getOutreachStatus()
                    : p.getOutreachStatus() == ProspectStatus.UNCONTACTED ? ProspectStatus.CONTACTED : null;
            if (next == ProspectStatus.UNCONTACTED) {
                throw new IllegalArgumentException("A prospect with outreach is no longer Uncontacted.");
            }

            record(p, admin, ProspectActivityType.OUTREACH, channel, request.getDetails().trim(), when);

            if (p.getLastContactedAt() == null || when.isAfter(p.getLastContactedAt())) {
                p.setLastContactedAt(when);
            }
            changeStatus(p, admin, next);

        } else {
            throw new IllegalArgumentException("Only notes and outreach can be added.");
        }

        prospectRepository.saveAndFlush(p);

        return detailOf(p);
    }

    void record(Prospect p, Employee actor, ProspectActivityType type, OutreachChannel channel,
                String details, LocalDateTime occurredAt) {
        activityRepository.save(ProspectActivity.builder()
                .prospect(p)
                .activityType(type)
                .channel(channel)
                .details(details)
                .occurredAt(occurredAt)
                .employee(actor)
                .employeeName(actor.getName())
                .createdAt(BusinessClock.now())
                .build());
    }

    // ---- bulk assignment --------------------------------------------------------

    // Converted and unknown ids are reported as skipped.
    @Transactional
    public BulkOperationResult bulkAssign(List<Long> ids, Long assigneeId) {

        Employee admin = currentUserService.getCurrentEmployee();
        Employee assignee = employee(assigneeId);

        List<Long> succeeded = new ArrayList<>();
        List<Long> skipped = new ArrayList<>();

        // locked in id order, so two bulk requests cannot deadlock each other
        for (Long id : ids.stream().filter(Objects::nonNull).distinct().sorted().toList()) {

            Optional<Prospect> found = prospectRepository.findLockedById(id);

            if (found.isEmpty() || found.get().isConverted()) {
                skipped.add(id);
                continue;
            }

            assign(found.get(), admin, assignee);
            succeeded.add(id);
        }

        return new BulkOperationResult(succeeded, skipped);
    }

    // ---- export -----------------------------------------------------------------

    // The same filtered, sorted set the list shows. `ids` = exactly those rows;
    // otherwise every matching row except `excludeIds`.
    @Transactional
    public List<Prospect> findForExport(ProspectSearchCriteria criteria, List<Long> ids, List<Long> excludeIds,
                                        String sortBy, String sortDir) {

        Specification<Prospect> spec = SpecificationUtil.and(Arrays.asList(
                ProspectSpecifications.matching(criteria),
                ProspectSpecifications.hasIds(ids),
                ProspectSpecifications.notInIds(excludeIds)));

        long matching = prospectRepository.count(spec);

        if (matching > EXPORT_MAX_ROWS) {
            throw new IllegalArgumentException("This export would contain " + matching + " prospects; at most "
                    + EXPORT_MAX_ROWS + " can be exported at once. Please narrow the filters.");
        }

        List<Prospect> rows = prospectRepository
                .findAll(spec, PageRequest.of(0, EXPORT_MAX_ROWS, sort(sortBy, sortDir)))
                .getContent();

        activityLogService.log(currentUserService.getCurrentEmployee(),
                ActivityModule.SYSTEM, ActivityAction.EXPORT, null, null,
                "Exported " + rows.size() + " prospect(s)");

        return rows;
    }

    // ---- summary and filter options ---------------------------------------------

    @Transactional(readOnly = true)
    public Summary summary() {

        Map<ProspectStatus, Long> open = new java.util.EnumMap<>(ProspectStatus.class);
        long converted = 0;
        long total = 0;

        for (Object[] r : prospectRepository.countByStatusAndConversion()) {
            long n = ((Number) r[2]).longValue();
            total += n;
            if (((Number) r[1]).intValue() == 1) {
                converted += n;
            } else {
                open.merge((ProspectStatus) r[0], n, Long::sum);
            }
        }

        return new Summary(total,
                open.getOrDefault(ProspectStatus.UNCONTACTED, 0L),
                open.getOrDefault(ProspectStatus.CONTACTED, 0L),
                open.getOrDefault(ProspectStatus.INTERESTED, 0L),
                open.getOrDefault(ProspectStatus.NOT_INTERESTED, 0L),
                open.getOrDefault(ProspectStatus.UNRESPONSIVE, 0L),
                converted,
                total == 0 ? 0 : Math.round(converted * 1000.0 / total) / 10.0);
    }

    @Transactional(readOnly = true)
    public FilterOptions filterOptions() {
        return new FilterOptions(prospectRepository.findDistinctProviders(),
                prospectRepository.findDistinctEmailStatuses(),
                prospectRepository.findDistinctSeniorities(),
                batchRepository.findAllByOrderByCreatedAtDescIdDesc(PageRequest.of(0, 100)).stream()
                        .map(b -> new BatchOption(b.getId(), b.getFileName(), b.getCreatedAt()))
                        .toList());
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
