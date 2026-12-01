package com.compact.crm.specification;

import com.compact.crm.dto.search.ProspectSearchCriteria;
import com.compact.crm.entity.Prospect;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

public final class ProspectSpecifications {

    private ProspectSpecifications() {
    }

    public static Specification<Prospect> matching(ProspectSearchCriteria c) {

        return SpecificationUtil.and(Arrays.asList(
                fetchAssignee(),
                containsAny(c.getSearch(), "fullName", "companyName", "jobTitle", "email", "workPhone",
                        "mobilePhone", "linkedinUrl"),
                in("outreachStatus", c.getOutreachStatus()),
                conversion(c.getConversion()),
                relatedIdIn("assignedEmployee", c.getAssignedEmployeeId()),
                relatedIdIn("importBatch", c.getImportBatchId()),
                in("provider", c.getProvider()),
                in("emailStatus", c.getEmailStatus()),
                in("seniority", c.getSeniority()),
                present("email", c.getHasEmail()),
                present("linkedinUrl", c.getHasLinkedin()),
                containsAny(c.getCompany(), "companyName"),
                containsAny(c.getJobTitle(), "jobTitle"),
                containsAny(c.getDepartment(), "department"),
                containsAny(c.getLocation(), "city", "state", "country"),
                containsAny(c.getIndustry(), "industry"),
                between("createdAt",
                        c.getCreatedFrom() == null ? null : c.getCreatedFrom().atStartOfDay(),
                        c.getCreatedTo() == null ? null : c.getCreatedTo().plusDays(1).atStartOfDay()),
                between("lastContactedAt",
                        c.getLastContactedFrom() == null ? null : c.getLastContactedFrom().atStartOfDay(),
                        c.getLastContactedTo() == null ? null : c.getLastContactedTo().plusDays(1).atStartOfDay())
        ));
    }

    // One query for the page instead of one per row; skipped on the count query.
    private static Specification<Prospect> fetchAssignee() {
        return (root, query, cb) -> {
            if (query.getResultType() != Long.class && query.getResultType() != long.class) {
                root.fetch("assignedEmployee", JoinType.LEFT);
            }
            return cb.conjunction();
        };
    }

    private static Specification<Prospect> containsAny(String text, String... fields) {

        if (text == null || text.isBlank()) {
            return null;
        }

        String like = "%" + text.trim().toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";

        return (root, query, cb) -> {
            List<Predicate> any = new ArrayList<>();
            for (String field : fields) {
                any.add(cb.like(cb.lower(root.<String>get(field)), like, '\\'));
            }
            return cb.or(any.toArray(new Predicate[0]));
        };
    }

    private static <V> Specification<Prospect> in(String field, Collection<V> values) {
        List<V> selected = SpecificationUtil.selected(values);
        return selected == null ? null : (root, query, cb) -> root.get(field).in(selected);
    }

    private static Specification<Prospect> relatedIdIn(String relation, Collection<Long> ids) {
        List<Long> selected = SpecificationUtil.selected(ids);
        return selected == null ? null : (root, query, cb) -> root.get(relation).get("id").in(selected);
    }

    private static Specification<Prospect> conversion(String value) {
        if ("CONVERTED".equalsIgnoreCase(value)) {
            return (root, query, cb) -> cb.isNotNull(root.get("convertedAt"));
        }
        if ("NOT_CONVERTED".equalsIgnoreCase(value)) {
            return (root, query, cb) -> cb.isNull(root.get("convertedAt"));
        }
        return null;
    }

    private static Specification<Prospect> present(String field, String value) {
        if ("YES".equalsIgnoreCase(value)) {
            return (root, query, cb) -> cb.isNotNull(root.get(field));
        }
        if ("NO".equalsIgnoreCase(value)) {
            return (root, query, cb) -> cb.isNull(root.get(field));
        }
        return null;
    }

    // [from, to)
    private static Specification<Prospect> between(String field, LocalDateTime from, LocalDateTime to) {
        if (from == null && to == null) {
            return null;
        }
        return (root, query, cb) -> {
            List<Predicate> all = new ArrayList<>();
            if (from != null) {
                all.add(cb.greaterThanOrEqualTo(root.<LocalDateTime>get(field), from));
            }
            if (to != null) {
                all.add(cb.lessThan(root.<LocalDateTime>get(field), to));
            }
            return cb.and(all.toArray(new Predicate[0]));
        };
    }

    // At this company (ProspectNormalizer.company key), with a name containing
    // every word of nameKey, in any order. Name keys hold only letters, digits
    // and single spaces, so there are no LIKE wildcards to escape.
    public static Specification<Prospect> sameNameAtCompany(String companyKey, String nameKey) {
        return (root, query, cb) -> {
            List<Predicate> all = new ArrayList<>();
            all.add(cb.equal(root.get("companyKey"), companyKey));
            var padded = cb.concat(cb.concat(" ", root.<String>get("nameKey")), " ");
            Arrays.stream(nameKey.split(" ")).distinct()
                    .forEach(word -> all.add(cb.like(padded, "% " + word + " %")));
            return cb.and(all.toArray(new Predicate[0]));
        };
    }

    public static Specification<Prospect> hasIds(List<Long> ids) {
        return ids == null || ids.isEmpty() ? null : (root, query, cb) -> root.get("id").in(ids);
    }

    public static Specification<Prospect> notInIds(Collection<Long> ids) {
        List<Long> excluded = SpecificationUtil.selected(ids);
        return excluded == null ? null : (root, query, cb) -> cb.not(root.get("id").in(excluded));
    }
}
