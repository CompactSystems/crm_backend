package com.compact.crm.specification;

import com.compact.crm.entity.FollowUp;
import com.compact.crm.entity.Opportunity;
import com.compact.crm.entity.OpportunityBattery;
import com.compact.crm.entity.OpportunityProduct;
import com.compact.crm.enums.FollowUpStatus;
import com.compact.crm.enums.LeadValidity;
import com.compact.crm.enums.SalesStageType;
import com.compact.crm.service.OpportunityWorkflow;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Fetch;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

public final class OpportunitySpecifications {

    private OpportunitySpecifications() {
    }

    public static Specification<Opportunity> search(String search) {

        if (search == null || search.isBlank()) {
            return null;
        }

        String like = "%" + search.toLowerCase() + "%";

        return (root, query, cb) -> cb.or(
                cb.like(cb.lower(root.get("title")), like),
                cb.like(cb.lower(root.get("lead").get("companyName")), like),
                cb.like(cb.lower(root.get("lead").get("contactPerson")), like),
                cb.like(cb.lower(root.get("lead").get("phone")), like),
                cb.like(cb.lower(root.get("lead").get("email")), like),
                cb.like(cb.lower(root.get("contactPerson")), like),
                cb.like(cb.lower(root.get("contactPhone")), like),
                cb.like(cb.lower(root.get("contactEmail")), like),
                cb.like(cb.lower(root.get("salesStage").get("name")), like)
        );
    }

    public static Specification<Opportunity> hasStageName(String stageName) {

        if (stageName == null || stageName.isBlank()) {
            return null;
        }

        return (root, query, cb) -> cb.equal(root.get("salesStage").get("name"), stageName);
    }

    public static Specification<Opportunity> excludingStageNames(List<String> stageNames) {

        if (stageNames == null || stageNames.isEmpty()) {
            return null;
        }

        return (root, query, cb) -> cb.not(root.get("salesStage").get("name").in(stageNames));
    }

    // Multi-value filters: a record matches when it has ANY of the selected
    // values (OR within one filter); different filters are AND-ed by
    // SpecificationUtil.and. A null / empty selection means "no restriction".

    public static Specification<Opportunity> hasSalesStageId(Collection<Long> salesStageIds) {

        List<Long> ids = SpecificationUtil.selected(salesStageIds);

        if (ids == null) {
            return null;
        }

        return (root, query, cb) -> root.get("salesStage").get("id").in(ids);
    }

    public static Specification<Opportunity> hasAssignedEmployeeId(Collection<Long> employeeIds) {

        List<Long> ids = SpecificationUtil.selected(employeeIds);

        if (ids == null) {
            return null;
        }

        return (root, query, cb) -> root.get("assignedEmployee").get("id").in(ids);
    }

    public static Specification<Opportunity> hasIndustryId(Collection<Long> industryIds) {

        List<Long> ids = SpecificationUtil.selected(industryIds);

        if (ids == null) {
            return null;
        }

        return (root, query, cb) -> root.get("lead").get("industry").get("id").in(ids);
    }

    public static Specification<Opportunity> hasLeadValidity(Collection<LeadValidity> validities) {

        List<LeadValidity> values = SpecificationUtil.selected(validities);

        if (values == null) {
            return null;
        }

        return (root, query, cb) -> root.get("leadValidity").in(values);
    }

    // The Opportunity's OWN products (opportunity_products), not the Lead's:
    // reports must follow the current requirement, which may have changed
    // since conversion. EXISTS keeps one row per Opportunity (no duplicates
    // when it has several matching line items).
    public static Specification<Opportunity> hasProductId(Collection<Long> productIds) {

        List<Long> ids = SpecificationUtil.selected(productIds);

        if (ids == null) {
            return null;
        }

        return (root, query, cb) -> {

            Subquery<Long> subquery = query.subquery(Long.class);
            Root<OpportunityProduct> op = subquery.from(OpportunityProduct.class);

            subquery.select(op.<Long>get("id"));
            subquery.where(
                    cb.equal(op.get("opportunity"), root),
                    op.get("product").get("id").in(ids)
            );

            return cb.exists(subquery);
        };
    }

    public static Specification<Opportunity> hasBatteryId(Collection<Long> batteryIds) {

        List<Long> ids = SpecificationUtil.selected(batteryIds);

        if (ids == null) {
            return null;
        }

        return (root, query, cb) -> {

            Subquery<Long> subquery = query.subquery(Long.class);
            Root<OpportunityBattery> ob = subquery.from(OpportunityBattery.class);

            subquery.select(ob.<Long>get("id"));
            subquery.where(
                    cb.equal(ob.get("opportunity"), root),
                    ob.get("battery").get("id").in(ids)
            );

            return cb.exists(subquery);
        };
    }

    public static Specification<Opportunity> createdBetween(LocalDateTime from, LocalDateTime to) {

        if (from == null && to == null) {
            return null;
        }

        return (root, query, cb) -> {

            if (from != null && to != null) {
                return cb.between(root.get("createdAt"), from, to);
            }

            if (from != null) {
                return cb.greaterThanOrEqualTo(root.get("createdAt"), from);
            }

            return cb.lessThan(root.get("createdAt"), to);
        };
    }

    public static Specification<Opportunity> expectedClosingBetween(LocalDate from, LocalDate to) {

        if (from == null && to == null) {
            return null;
        }

        return (root, query, cb) -> {

            if (from != null && to != null) {
                return cb.between(root.get("expectedClosingDate"), from, to);
            }

            if (from != null) {
                return cb.greaterThanOrEqualTo(root.get("expectedClosingDate"), from);
            }

            return cb.lessThanOrEqualTo(root.get("expectedClosingDate"), to);
        };
    }

    public static Specification<Opportunity> valueBetween(Double min, Double max) {

        if (min == null && max == null) {
            return null;
        }

        return (root, query, cb) -> {

            if (min != null && max != null) {
                return cb.between(root.get("productValue"), min, max);
            }

            if (min != null) {
                return cb.greaterThanOrEqualTo(root.get("productValue"), min);
            }

            return cb.lessThanOrEqualTo(root.get("productValue"), max);
        };
    }


    // ---- Workflow warnings (closing date / next action / postponed review) ----

    // Stage types that mean "no longer being worked" (WON, LOST, POSTPONED).
    private static final List<SalesStageType> NON_ACTIVE_TYPES = java.util.Arrays.stream(SalesStageType.values())
            .filter(t -> !t.isActive())
            .toList();

    // Still being worked: a typed stage whose type is active, or a custom
    // (untyped) stage. Mirrors OpportunityWorkflow.isActive and - being type
    // based - is unaffected by an Admin renaming a stage or by a custom
    // stage being given a reserved-looking name.
    private static jakarta.persistence.criteria.Predicate activePredicate(
            jakarta.persistence.criteria.Root<Opportunity> root,
            jakarta.persistence.criteria.CriteriaBuilder cb) {

        jakarta.persistence.criteria.Path<Object> type = root.get("salesStage").get("stageType");

        return cb.or(
                cb.isNull(type),
                cb.not(type.in(NON_ACTIVE_TYPES))
        );
    }

    public static Specification<Opportunity> activeStage() {
        return (root, query, cb) -> activePredicate(root, cb);
    }

    // Filter by stable stage type (e.g. the Postponed / Lost pages), so a
    // renamed core stage still shows up where it should.
    public static Specification<Opportunity> hasStageType(SalesStageType stageType) {

        if (stageType == null) {
            return null;
        }

        return (root, query, cb) -> cb.equal(root.get("salesStage").get("stageType"), stageType);
    }

    // Opportunities that belong to a retired historical stage's page: still in
    // that stage, or moved out of it (stored provenance) into the main stage
    // it was retired into and still there - one reopened since is no longer
    // listed. See LegacyStageRetirement.
    public static Specification<Opportunity> formerStageType(SalesStageType former) {

        if (former == null) {
            return null;
        }

        SalesStageType into = former.retiredInto();

        return (root, query, cb) -> {

            jakarta.persistence.criteria.Path<Object> type = root.get("salesStage").get("stageType");
            jakarta.persistence.criteria.Predicate stillThere = cb.equal(type, former);

            if (into == null) {
                return stillThere;
            }

            return cb.or(stillThere, cb.and(
                    cb.equal(type, into),
                    cb.equal(root.get("retiredStageType"), former)));
        };
    }

    // Opportunities that must have a next follow-up: an active stage or
    // POSTPONED (see OpportunityWorkflow.requiresNextFollowUp).
    public static Specification<Opportunity> requiresNextFollowUp() {

        return (root, query, cb) -> cb.or(
                activePredicate(root, cb),
                cb.equal(root.get("salesStage").get("stageType"), SalesStageType.POSTPONED));
    }

    // Active Opportunity whose expected closing date is before `today`.
    public static Specification<Opportunity> closingDateExpired(LocalDate today) {

        return (root, query, cb) -> cb.and(
                cb.isNotNull(root.get("expectedClosingDate")),
                cb.lessThan(root.<LocalDate>get("expectedClosingDate"), today),
                activePredicate(root, cb)
        );
    }

    // No QUALIFYING follow-up on the Opportunity itself or on its originating
    // Lead: PENDING, scheduled `now` or later, with a described next action
    // (remarks of at least FollowUpRules.MIN_NEXT_ACTION_LENGTH characters) -
    // the same definition as service.FollowUpRules.
    public static Specification<Opportunity> noQualifyingFollowUp(LocalDateTime now) {

        return (root, query, cb) -> {

            Subquery<Long> sub = query.subquery(Long.class);
            Root<FollowUp> followUp = sub.from(FollowUp.class);

            sub.select(followUp.<Long>get("id")).where(
                    cb.equal(followUp.get("status"), FollowUpStatus.PENDING),
                    cb.greaterThanOrEqualTo(followUp.<LocalDateTime>get("scheduledDate"), now),
                    cb.isNotNull(followUp.get("remarks")),
                    cb.greaterThanOrEqualTo(
                            cb.length(cb.trim(followUp.<String>get("remarks"))),
                            com.compact.crm.service.FollowUpRules.MIN_NEXT_ACTION_LENGTH),
                    cb.or(
                            cb.equal(followUp.get("opportunity").get("id"), root.get("id")),
                            cb.equal(followUp.get("lead").get("id"), root.get("lead").get("id"))
                    )
            );

            return cb.not(cb.exists(sub));
        };
    }

    // POSTPONED, review date reached, and not yet acknowledged for that date.
    public static Specification<Opportunity> postponedReminderDue(LocalDate today) {

        return (root, query, cb) -> cb.and(
                cb.equal(root.get("salesStage").get("stageType"), SalesStageType.POSTPONED),
                cb.isNotNull(root.get("postponedReviewDate")),
                cb.lessThanOrEqualTo(root.<LocalDate>get("postponedReviewDate"), today),
                cb.or(
                        cb.isNull(root.get("postponedReminderAcknowledgedFor")),
                        cb.notEqual(root.get("postponedReminderAcknowledgedFor"), root.get("postponedReviewDate"))
                )
        );
    }

    // RBAC scope - the Opportunity's own assignedEmployee (same source
    // getAuthorizedOpportunity uses); the Lead's assignee plays no part.
    public static Specification<Opportunity> ownerIn(List<Long> employeeIds) {

        if (employeeIds == null) {
            return null;
        }

        return (root, query, cb) -> root.get("assignedEmployee").get("id").in(employeeIds);
    }

    public static Specification<Opportunity> hasIds(List<Long> ids) {

        if (ids == null) {
            return null;
        }

        return (root, query, cb) -> root.get("id").in(ids);
    }

    // "All matching records except the ones the user unticked" - see the
    // export's excludeIds. Null / empty excludes nothing.
    public static Specification<Opportunity> notInIds(Collection<Long> ids) {

        List<Long> excluded = SpecificationUtil.selected(ids);

        if (excluded == null) {
            return null;
        }

        return (root, query, cb) -> cb.not(root.get("id").in(excluded));
    }

    // Opportunity is returned to the frontend whole (controller.
    // OpportunityController), and its lead - EAGER by default, same as
    // salesStage - is serialized in full too (pages/Opportunities.jsx reads
    // lead.companyName / assignedEmployee.name). Left un-fetched, a
    // Criteria/Specification list query hits the DB separately per row for
    // salesStage, lead, lead.industry, lead.leadSource AND
    // lead.assignedEmployee - up to 250 extra queries for a 50-row page.
    // All single-valued (no cartesian row multiplication), so one LEFT JOIN
    // chain is safe with pagination. Skipped on the count query, same as
    // LeadSpecifications.fetchAssociations.
    public static Specification<Opportunity> fetchAssociations() {

        return (root, query, cb) -> {

            if (query.getResultType() != Long.class && query.getResultType() != long.class) {
                root.fetch("salesStage", JoinType.LEFT);
                Fetch<Opportunity, ?> leadFetch = root.fetch("lead", JoinType.LEFT);
                leadFetch.fetch("industry", JoinType.LEFT);
                leadFetch.fetch("leadSource", JoinType.LEFT);
                leadFetch.fetch("assignedEmployee", JoinType.LEFT);
                root.fetch("assignedEmployee", JoinType.LEFT);
            }

            return cb.conjunction();
        };
    }
}
