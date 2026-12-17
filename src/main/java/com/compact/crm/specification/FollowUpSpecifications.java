package com.compact.crm.specification;

import com.compact.crm.entity.FollowUp;
import com.compact.crm.entity.Lead;
import com.compact.crm.entity.Opportunity;
import com.compact.crm.enums.FollowUpStatus;
import jakarta.persistence.criteria.Fetch;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.jpa.domain.Specification;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

public final class FollowUpSpecifications {

    private FollowUpSpecifications() {
    }

    // Search + ownerIn both need to reach lead.assignedEmployee /
    // opportunity.lead.assignedEmployee via LEFT JOINs (a FollowUp belongs
    // to exactly one of Lead or Opportunity). Combining two Specifications
    // that each independently join the same association can otherwise
    // duplicate rows, so both mark the query distinct.
    public static Specification<FollowUp> search(String search) {

        if (search == null || search.isBlank()) {
            return null;
        }

        String like = "%" + search.toLowerCase() + "%";

        return (root, query, cb) -> {

            query.distinct(true);

            Join<FollowUp, Lead> leadJoin = root.join("lead", JoinType.LEFT);
            Join<FollowUp, Opportunity> oppJoin = root.join("opportunity", JoinType.LEFT);
            Join<Opportunity, Lead> oppLeadJoin = oppJoin.join("lead", JoinType.LEFT);

            return cb.or(
                    cb.like(cb.lower(cb.coalesce(root.get("remarks"), "")), like),
                    cb.like(cb.lower(root.get("activityType").get("name")), like),
                    cb.like(cb.lower(root.get("employee").get("name")), like),
                    cb.like(cb.lower(cb.coalesce(leadJoin.get("companyName"), "")), like),
                    cb.like(cb.lower(cb.coalesce(oppLeadJoin.get("companyName"), "")), like),
                    cb.like(cb.lower(cb.coalesce(oppJoin.get("title"), "")), like),
                    cb.like(cb.lower(cb.coalesce(leadJoin.get("contactPerson"), "")), like),
                    cb.like(cb.lower(cb.coalesce(oppLeadJoin.get("contactPerson"), "")), like)
            );
        };
    }

    // The WhatsApp Messages "Follow-up Reminders" search: contact, company, phone,
    // opportunity title, activity type and the follow-up's remarks. LIKE wildcards
    // typed by the user are escaped. A number typed as "98765 43210" or
    // "+91 98765-43210" finds 9876543210 however it was stored: spaces, dashes,
    // dots, brackets and "+" are removed on both sides before comparing.
    public static Specification<FollowUp> reminderSearch(String search) {

        if (search == null || search.isBlank()) {
            return null;
        }

        String term = search.strip().toLowerCase();
        String like = "%" + term.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        String digits = term.replaceAll("[\\s().+-]", "");
        // a leading 91 / 0 country or trunk prefix must not stop a match on the stored 10 digits
        String local = digits.length() > 10 && digits.startsWith("91") ? digits.substring(2) : digits;

        return (root, query, cb) -> {

            Join<FollowUp, Lead> leadJoin = root.join("lead", JoinType.LEFT);
            Join<FollowUp, Opportunity> oppJoin = root.join("opportunity", JoinType.LEFT);
            Join<Opportunity, Lead> oppLeadJoin = oppJoin.join("lead", JoinType.LEFT);

            List<jakarta.persistence.criteria.Predicate> any = new java.util.ArrayList<>();

            for (jakarta.persistence.criteria.Expression<String> path : List.of(
                    cb.coalesce(root.<String>get("remarks"), ""),
                    cb.coalesce(root.get("activityType").<String>get("name"), ""),
                    cb.coalesce(leadJoin.<String>get("companyName"), ""),
                    cb.coalesce(oppLeadJoin.<String>get("companyName"), ""),
                    cb.coalesce(leadJoin.<String>get("contactPerson"), ""),
                    cb.coalesce(oppLeadJoin.<String>get("contactPerson"), ""),
                    cb.coalesce(oppJoin.<String>get("contactPerson"), ""),
                    cb.coalesce(oppJoin.<String>get("title"), ""))) {
                any.add(cb.like(cb.lower(path), like, '\\'));
            }

            if (digits.length() >= 3 && digits.chars().allMatch(Character::isDigit)) {

                for (jakarta.persistence.criteria.Expression<String> phone : List.of(
                        cb.coalesce(oppJoin.<String>get("contactPhone"), ""),
                        cb.coalesce(leadJoin.<String>get("phone"), ""),
                        cb.coalesce(oppLeadJoin.<String>get("phone"), ""))) {

                    jakarta.persistence.criteria.Expression<String> plain = phone;

                    for (String junk : new String[]{" ", "-", ".", "(", ")", "+"}) {
                        plain = cb.function("replace", String.class, plain, cb.literal(junk), cb.literal(""));
                    }

                    any.add(cb.like(plain, "%" + digits + "%"));

                    if (!local.equals(digits)) {
                        any.add(cb.like(plain, "%" + local + "%"));
                    }
                }
            }

            return cb.or(any.toArray(new jakarta.persistence.criteria.Predicate[0]));
        };
    }

    // Multi-value filters: ANY of the selected values (OR within one
    // filter); different filters are AND-ed. Null / empty = no restriction.
    public static Specification<FollowUp> hasStatus(Collection<FollowUpStatus> statuses) {

        List<FollowUpStatus> values = SpecificationUtil.selected(statuses);

        if (values == null) {
            return null;
        }

        return (root, query, cb) -> root.get("status").in(values);
    }

    public static Specification<FollowUp> hasActivityTypeId(Collection<Long> activityTypeIds) {

        List<Long> ids = SpecificationUtil.selected(activityTypeIds);

        if (ids == null) {
            return null;
        }

        return (root, query, cb) -> root.get("activityType").get("id").in(ids);
    }

    // The employee assigned to carry out the follow-up (FollowUp.employee)
    // - distinct from record ownership/RBAC scope (ownerIn below).
    public static Specification<FollowUp> hasEmployeeId(Collection<Long> employeeIds) {

        List<Long> ids = SpecificationUtil.selected(employeeIds);

        if (ids == null) {
            return null;
        }

        return (root, query, cb) -> root.get("employee").get("id").in(ids);
    }

    public static Specification<FollowUp> hasLeadId(Long leadId) {

        if (leadId == null) {
            return null;
        }

        return (root, query, cb) -> cb.equal(root.get("lead").get("id"), leadId);
    }

    public static Specification<FollowUp> hasOpportunityId(Long opportunityId) {

        if (opportunityId == null) {
            return null;
        }

        return (root, query, cb) -> cb.equal(root.get("opportunity").get("id"), opportunityId);
    }

    public static Specification<FollowUp> scheduledBetween(LocalDateTime from, LocalDateTime to) {

        if (from == null && to == null) {
            return null;
        }

        return (root, query, cb) -> {

            if (from != null && to != null) {
                return cb.between(root.get("scheduledDate"), from, to);
            }

            if (from != null) {
                return cb.greaterThanOrEqualTo(root.get("scheduledDate"), from);
            }

            return cb.lessThan(root.get("scheduledDate"), to);
        };
    }

    // RBAC scope - a FollowUp's owner is whichever parent (Lead, or
    // Opportunity's Lead) is set, same resolution
    // FollowUpService.getAuthorizedFollowUp already uses.
    public static Specification<FollowUp> ownerIn(List<Long> employeeIds) {

        if (employeeIds == null) {
            return null;
        }

        return (root, query, cb) -> {

            query.distinct(true);

            Join<FollowUp, Lead> leadJoin = root.join("lead", JoinType.LEFT);
            Join<FollowUp, Opportunity> oppJoin = root.join("opportunity", JoinType.LEFT);
            Join<Opportunity, Lead> oppLeadJoin = oppJoin.join("lead", JoinType.LEFT);

            // a follow-up on an Opportunity belongs to the Opportunity's own
            // assignee; one without an Opportunity to its Lead's
            return cb.or(
                    cb.and(cb.isNull(oppJoin.get("id")), leadJoin.get("assignedEmployee").get("id").in(employeeIds)),
                    oppJoin.get("assignedEmployee").get("id").in(employeeIds)
            );
        };
    }

    // "All matching records except the ones the user unticked".
    public static Specification<FollowUp> notInIds(Collection<Long> ids) {

        List<Long> excluded = SpecificationUtil.selected(ids);

        if (excluded == null) {
            return null;
        }

        return (root, query, cb) -> cb.not(root.get("id").in(excluded));
    }

    public static Specification<FollowUp> hasIds(List<Long> ids) {

        if (ids == null) {
            return null;
        }

        return (root, query, cb) -> root.get("id").in(ids);
    }

    // FollowUp is returned to the frontend whole (controller.
    // FollowUpController) with FOUR EAGER-by-default to-one associations -
    // lead, opportunity, employee, activityType - each pulling in its own
    // sub-graph (opportunity drags its lead too). Left un-fetched, a
    // Criteria/Specification list query hits the DB separately per row for
    // every one of them. All single-valued, so one LEFT JOIN chain is safe
    // with pagination; skipped on the count query, same as
    // LeadSpecifications.fetchAssociations.
    public static Specification<FollowUp> fetchAssociations() {

        return (root, query, cb) -> {

            if (query.getResultType() != Long.class && query.getResultType() != long.class) {

                Fetch<FollowUp, ?> leadFetch = root.fetch("lead", JoinType.LEFT);
                leadFetch.fetch("industry", JoinType.LEFT);
                leadFetch.fetch("leadSource", JoinType.LEFT);
                leadFetch.fetch("assignedEmployee", JoinType.LEFT);

                Fetch<FollowUp, ?> oppFetch = root.fetch("opportunity", JoinType.LEFT);
                oppFetch.fetch("salesStage", JoinType.LEFT);
                Fetch<?, ?> oppLeadFetch = oppFetch.fetch("lead", JoinType.LEFT);
                oppLeadFetch.fetch("industry", JoinType.LEFT);
                oppLeadFetch.fetch("leadSource", JoinType.LEFT);
                oppLeadFetch.fetch("assignedEmployee", JoinType.LEFT);
                oppFetch.fetch("assignedEmployee", JoinType.LEFT);

                root.fetch("employee", JoinType.LEFT);
                root.fetch("activityType", JoinType.LEFT);
            }

            return cb.conjunction();
        };
    }
}
