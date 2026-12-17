package com.compact.crm.service;

import com.compact.crm.dto.response.FollowUpReminderListResponse;
import com.compact.crm.dto.response.FollowUpReminderResponse;
import com.compact.crm.entity.Employee;
import com.compact.crm.entity.FollowUp;
import com.compact.crm.entity.Lead;
import com.compact.crm.entity.Opportunity;
import com.compact.crm.enums.FollowUpStatus;
import com.compact.crm.repository.FollowUpRepository;
import com.compact.crm.security.AccessControlService;
import com.compact.crm.security.CurrentUserService;
import com.compact.crm.specification.FollowUpSpecifications;
import com.compact.crm.specification.SpecificationUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.compact.crm.security.AccessControlService.FOLLOWUP_VIEW;
import static com.compact.crm.security.AccessControlService.WHATSAPP_SEND;

// "Follow-up Reminders from CRM" on the WhatsApp Messages page reads the CRM's own
// follow-ups (the Follow-ups page's FollowUp rows); there is no second copy.
//
// Unlike the AMC list this adds NO access. A caller needs BOTH FOLLOWUP_VIEW and
// WHATSAPP_SEND, and sees the follow-ups inside the NARROWER of the two scopes
// (OWN / TEAM / ALL, resolved exactly as the Follow-ups page and exports do):
// whoever may not see a follow-up on the Follow-ups page cannot read it here, and
// whoever may not send WhatsApp cannot read anything here.
//
// Read-only, and only the small FollowUpReminderResponse projection is returned.
// Whether a number may then be messaged is decided afterwards by the existing
// opt-out lookup (/api/whatsapp-consent/lookup), exactly as for an uploaded sheet.
//
// Every status is LISTED (so history is visible), but only PENDING follow-ups are
// eligible: a COMPLETED, MISSED or CANCELLED one is finished or abandoned work, so
// a "following up" message about it could be wrong or unwelcome. Those come back
// with eligible=false and the reason, are never selectable, and a follow-up that
// changes status after being selected is blocked on the next read. Preparing or
// opening a message never changes a follow-up.
@Service
@RequiredArgsConstructor
public class FollowUpReminderService {

    public static final int MAX_PAGE_SIZE = 100;
    public static final int MAX_LOOKUP_IDS = 200;
    private static final int MAX_SEARCH_LENGTH = 100;

    private final FollowUpRepository followUpRepository;
    private final AccessControlService accessControlService;
    private final CurrentUserService currentUserService;

    // Every follow-up in the caller's scope, whatever its status, newest first
    // (like the Follow-ups page's All view); status = PENDING lists the actionable
    // ones overdue first. `status` and the due-date range (inclusive calendar days)
    // only narrow what is shown - nothing is changed. Only PENDING ones are
    // eligible to be messaged; the rest are listed with the reason.
    @Transactional(readOnly = true)
    public FollowUpReminderListResponse search(String search, String statusText,
                                               String dueFromText, String dueToText, int page, int size) {

        List<Long> owners = visibleOwners();

        FollowUpStatus status = parseStatus(statusText);
        LocalDate dueFrom = parseDate(dueFromText, "dueFrom");
        LocalDate dueTo = parseDate(dueToText, "dueTo");

        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        int safePage = Math.max(page, 0);
        String term = search == null ? "" : search.strip();

        if (term.length() > MAX_SEARCH_LENGTH) {
            throw new IllegalArgumentException("Search text is too long.");
        }

        if (dueFrom != null && dueTo != null && dueTo.isBefore(dueFrom)) {
            throw new IllegalArgumentException("The due-date range ends before it starts.");
        }

        // two half-open bounds: [from 00:00, to+1 00:00) - a follow-up exactly at the
        // next midnight is not on the last day
        Specification<FollowUp> spec = SpecificationUtil.and(Arrays.asList(
                FollowUpSpecifications.fetchAssociations(),
                FollowUpSpecifications.ownerIn(owners),
                status == null ? null : FollowUpSpecifications.hasStatus(List.of(status)),
                dueFrom == null ? null : FollowUpSpecifications.scheduledBetween(dueFrom.atStartOfDay(), null),
                dueTo == null ? null : FollowUpSpecifications.scheduledBetween(null, dueTo.plusDays(1).atStartOfDay()),
                FollowUpSpecifications.reminderSearch(term)));

        // PENDING: overdue first. Anything else: most recent first. id keeps paging stable.
        Sort.Order byDate = status == FollowUpStatus.PENDING
                ? Sort.Order.asc("scheduledDate") : Sort.Order.desc("scheduledDate");

        Page<FollowUp> found = followUpRepository.findAll(spec,
                PageRequest.of(safePage, safeSize, Sort.by(byDate, Sort.Order.asc("id"))));

        return new FollowUpReminderListResponse(project(found.getContent()), List.of(),
                found.getNumber(), found.getSize(), found.getTotalElements(), found.getTotalPages());
    }

    // The current state of the follow-ups an employee picked, whatever their status
    // now. An id that is gone or outside the caller's scope comes back in missingIds
    // without saying which, so there is no way to probe other employees' records.
    @Transactional(readOnly = true)
    public FollowUpReminderListResponse lookup(List<Long> ids) {

        List<Long> owners = visibleOwners();

        if (ids == null || ids.isEmpty()) {
            throw new IllegalArgumentException("Select at least one follow-up.");
        }

        if (ids.size() > MAX_LOOKUP_IDS) {
            throw new IllegalArgumentException("At most " + MAX_LOOKUP_IDS + " follow-ups can be loaded at once.");
        }

        if (ids.stream().anyMatch(id -> id == null || id <= 0)) {
            throw new IllegalArgumentException("Every selection must be a follow-up id.");
        }

        List<Long> wanted = new ArrayList<>(new LinkedHashSet<>(ids));

        List<FollowUp> found = followUpRepository.findAll(SpecificationUtil.and(Arrays.asList(
                FollowUpSpecifications.fetchAssociations(),
                FollowUpSpecifications.ownerIn(owners),
                FollowUpSpecifications.hasIds(wanted))));

        Map<Long, FollowUp> byId = found.stream().collect(Collectors.toMap(FollowUp::getId, Function.identity(), (a, b) -> a));
        Set<Long> foundIds = byId.keySet();

        List<FollowUp> ordered = wanted.stream().filter(byId::containsKey).map(byId::get).toList();
        List<Long> missing = wanted.stream().filter(id -> !foundIds.contains(id)).toList();

        return new FollowUpReminderListResponse(project(ordered), missing, 0, Math.max(wanted.size(), 1), ordered.size(), 1);
    }

    // ------------------------------------------------------------ internals

    // blank = no filter; anything else must be a real value (400, not a 500)
    private static FollowUpStatus parseStatus(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return FollowUpStatus.valueOf(text.strip().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Status must be PENDING, COMPLETED, MISSED or CANCELLED.");
        }
    }

    private static LocalDate parseDate(String text, String name) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(text.strip());
        } catch (java.time.format.DateTimeParseException e) {
            throw new IllegalArgumentException(name + " must be a date as yyyy-mm-dd.");
        }
    }

    // null = every owner (ALL scope on both permissions); otherwise the owners'
    // ids. Throws AccessDenied (403) unless the caller holds both permissions.
    private List<Long> visibleOwners() {
        Employee employee = currentUserService.getCurrentEmployee();
        accessControlService.requirePermission(employee, WHATSAPP_SEND);
        return accessControlService.resolveExportEmployeeIds(employee, FOLLOWUP_VIEW, WHATSAPP_SEND);
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    static FollowUpReminderResponse toResponse(FollowUp f) {

        Opportunity opportunity = f.getOpportunity();
        Lead lead = f.getLead() != null ? f.getLead() : opportunity != null ? opportunity.getLead() : null;

        // The phone and the name it belongs to come from ONE record: the
        // Opportunity's own contact when it has a phone, else the Lead's.
        String oppPhone = opportunity == null ? null : clean(opportunity.getContactPhone());
        String phone;
        String name;

        if (oppPhone != null) {
            phone = oppPhone;
            name = clean(opportunity.getContactPerson());
            if (name == null && lead != null) {
                name = clean(lead.getContactPerson());
            }
        } else {
            phone = lead == null ? null : clean(lead.getPhone());
            name = lead == null ? null : clean(lead.getContactPerson());
            // an opportunity contact with no phone of its own still names the person
            if (name == null && opportunity != null) {
                name = clean(opportunity.getContactPerson());
            }
        }

        FollowUpStatus status = f.getStatus();
        String reason = null;

        if (status != FollowUpStatus.PENDING) {
            reason = "Follow-up is " + (status == null ? "without a status" : status.name().toLowerCase())
                    + " - only pending follow-ups can be sent a reminder";
        } else if (phone == null) {
            reason = "No phone number on the contact";
        }

        return new FollowUpReminderResponse(
                f.getId(),
                lead == null ? null : clean(lead.getCompanyName()),
                name,
                phone,
                f.getScheduledDate(),
                status == null ? null : status.name(),
                f.getActivityType() == null ? null : f.getActivityType().getName(),
                clean(f.getRemarks()),
                opportunity == null ? null : opportunity.getId(),
                opportunity == null ? null : clean(opportunity.getTitle()),
                opportunity == null || opportunity.getSalesStage() == null ? null : opportunity.getSalesStage().getName(),
                reason == null,
                reason);
    }

    private List<FollowUpReminderResponse> project(List<FollowUp> followUps) {
        return followUps.stream().map(FollowUpReminderService::toResponse).toList();
    }
}
