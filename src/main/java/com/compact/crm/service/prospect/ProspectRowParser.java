package com.compact.crm.service.prospect;

import com.compact.crm.entity.Prospect;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

// Turns mapped spreadsheet rows into unsaved Prospect objects, validating each
// one and optionally filling blank company fields from a separate company sheet.
// Nothing is invented: a value comes from the file or stays empty.
public final class ProspectRowParser {

    private static final int SOURCE_DATA_MAX_CHARS = 10_000;
    private static final int SOURCE_VALUE_MAX_CHARS = 2_000;
    private static final ObjectMapper JSON = new ObjectMapper();

    public record ParsedRow(int rowNumber, Prospect prospect, List<String> errors, List<String> warnings,
                            boolean companyJoined) {
        public boolean valid() {
            return errors.isEmpty();
        }
    }

    public record CompanyJoin(int matched, int unmatched, int ambiguous) {
    }

    public record Result(List<ParsedRow> rows, CompanyJoin companyJoin) {
    }

    private ProspectRowParser() {
    }

    public static Map<ProspectField, Integer> resolveMapping(
            Map<String, Integer> mapping, SpreadsheetReader.Sheet sheet, boolean companySheet) {

        Map<ProspectField, Integer> resolved = new EnumMap<>(ProspectField.class);

        if (mapping == null) {
            return resolved;
        }

        Set<Integer> used = new HashSet<>();

        mapping.forEach((key, column) -> {
            if (column == null) {
                return;
            }
            ProspectField field = ProspectField.byKey(key);
            if (companySheet && !field.companyLevel()) {
                throw new IllegalArgumentException(field.label() + " cannot come from the company sheet.");
            }
            if (column < 0 || column >= sheet.headers().size()) {
                throw new IllegalArgumentException("The mapping for " + field.label() + " points outside the sheet.");
            }
            if (!used.add(column)) {
                throw new IllegalArgumentException("One column is mapped to two fields. Map each column once.");
            }
            resolved.put(field, column);
        });

        return resolved;
    }

    public static Result parse(
            SpreadsheetReader.Sheet contacts, Map<ProspectField, Integer> mapping,
            SpreadsheetReader.Sheet companies, Map<ProspectField, Integer> companyMapping,
            String provider) {

        if (!mapping.containsKey(ProspectField.FULL_NAME) && !mapping.containsKey(ProspectField.FIRST_NAME)
                && !mapping.containsKey(ProspectField.LAST_NAME)) {
            throw new IllegalArgumentException("Map a name column (full name, or first / last name).");
        }

        CompanyIndex index = companies == null ? null : new CompanyIndex(companies, companyMapping);

        List<ParsedRow> rows = new ArrayList<>();
        int matched = 0;
        int unmatched = 0;
        int ambiguous = 0;

        for (SpreadsheetReader.Row row : contacts.rows()) {

            Map<ProspectField, String> values = new EnumMap<>(ProspectField.class);
            mapping.forEach((field, column) -> {
                String v = row.cell(column);
                if (v != null) {
                    values.put(field, clean(field, v));
                }
            });

            List<String> warnings = new ArrayList<>();
            Map<String, String> extra = unmapped(contacts.headers(), row, mapping.values());
            boolean joined = false;

            if (index != null) {
                CompanyIndex.Lookup lookup = index.find(values);
                if (lookup.ambiguous()) {
                    ambiguous++;
                    warnings.add("The company sheet has conflicting rows for this company, so none was attached.");
                } else if (lookup.values() == null) {
                    unmatched++;
                } else {
                    matched++;
                    joined = true;
                    // the contact's own value always wins
                    lookup.values().forEach(values::putIfAbsent);
                    lookup.extra().forEach((k, v) -> extra.putIfAbsent("Company sheet: " + k, v));
                }
            }

            rows.add(toRow(row.rowNumber(), values, extra, warnings, joined, provider));
        }

        return new Result(rows, index == null ? null : new CompanyJoin(matched, unmatched, ambiguous));
    }

    private static ParsedRow toRow(int rowNumber, Map<ProspectField, String> values, Map<String, String> extra,
                                   List<String> warnings, boolean joined, String provider) {

        List<String> errors = new ArrayList<>();

        values.forEach((field, v) -> {
            if (v.length() > field.maxLength()) {
                errors.add(field.label() + " is longer than " + field.maxLength() + " characters.");
            }
        });

        String email = values.get(ProspectField.EMAIL);
        if (email != null && !ProspectNormalizer.isValidEmail(email)) {
            errors.add("Email is not a valid address.");
        }

        // Unusable optional values are not stored as contact details; the
        // original text is kept with the source data.
        dropIfUnusable(values, extra, warnings, ProspectField.SECONDARY_EMAIL,
                ProspectNormalizer::isValidEmail, "Secondary email is not a valid address and was not used.");
        for (ProspectField phone : List.of(ProspectField.WORK_PHONE, ProspectField.MOBILE_PHONE)) {
            dropIfUnusable(values, extra, warnings, phone, v -> ProspectNormalizer.phone(v) != null,
                    phone.label() + " is not a complete phone number and was not used.");
        }

        String linkedin = values.get(ProspectField.LINKEDIN_URL);
        if (linkedin != null && ProspectNormalizer.linkedin(linkedin) == null) {
            warnings.add("The LinkedIn URL is not a personal profile link, so it is not used to find duplicates.");
        }

        String fullName = values.get(ProspectField.FULL_NAME);
        if (fullName == null) {
            fullName = String.join(" ", java.util.stream.Stream
                    .of(values.get(ProspectField.FIRST_NAME), values.get(ProspectField.LAST_NAME))
                    .filter(Objects::nonNull).toList()).trim();
        }

        if (ProspectNormalizer.name(fullName) == null) {
            errors.add("No person name.");
        } else if (fullName.length() > 255) {
            errors.add("The name is longer than 255 characters.");
        }

        boolean identifiable = values.containsKey(ProspectField.COMPANY_NAME)
                || ProspectNormalizer.email(email) != null
                || ProspectNormalizer.linkedin(linkedin) != null;
        if (!identifiable) {
            errors.add("Needs a company name, an email address or a LinkedIn profile as well as a name.");
        }

        Prospect prospect = new Prospect();
        values.forEach((field, v) -> {
            if (v.length() <= field.maxLength()) {
                field.apply(prospect, v);
            }
        });
        prospect.setFullName(fullName.isBlank() ? null : fullName);
        prospect.setProvider(provider);
        prospect.setSourceData(sourceData(extra, warnings));
        prospect.refreshKeys();

        return new ParsedRow(rowNumber, prospect, errors, warnings, joined);
    }

    private static void dropIfUnusable(Map<ProspectField, String> values, Map<String, String> extra,
                                       List<String> warnings, ProspectField field,
                                       java.util.function.Predicate<String> usable, String warning) {
        String v = values.get(field);
        if (v != null && !usable.test(v)) {
            values.remove(field);
            extra.put(field.label() + " (as supplied)", v);
            warnings.add(warning);
        }
    }

    private static String clean(ProspectField field, String value) {
        String v = value.trim();
        if (field == ProspectField.COMPANY_DESCRIPTION || field == ProspectField.FIT_NOTES
                || field == ProspectField.TARGET_TITLES) {
            return v;
        }
        // single-line fields: collapse stray line breaks and repeated spaces
        v = v.replaceAll("\\s+", " ");
        // a leading apostrophe is how spreadsheets mark a phone number as text
        if ((field == ProspectField.WORK_PHONE || field == ProspectField.MOBILE_PHONE
                || field == ProspectField.COMPANY_PHONE) && v.startsWith("'")) {
            v = v.substring(1).trim();
        }
        return v;
    }

    private static Map<String, String> unmapped(
            List<String> headers, SpreadsheetReader.Row row, java.util.Collection<Integer> mappedColumns) {

        Map<String, String> extra = new LinkedHashMap<>();
        for (int i = 0; i < headers.size(); i++) {
            String v = row.cell(i);
            if (v != null && !headers.get(i).isBlank() && !mappedColumns.contains(i)) {
                extra.put(headers.get(i),
                        v.length() > SOURCE_VALUE_MAX_CHARS ? v.substring(0, SOURCE_VALUE_MAX_CHARS) + "..." : v);
            }
        }
        return extra;
    }

    private static String sourceData(Map<String, String> extra, List<String> warnings) {

        Map<String, String> kept = new LinkedHashMap<>();
        int size = 0;
        boolean omitted = false;

        for (Map.Entry<String, String> e : extra.entrySet()) {
            size += e.getKey().length() + e.getValue().length() + 6;
            if (size > SOURCE_DATA_MAX_CHARS) {
                omitted = true;
                break;
            }
            kept.put(e.getKey(), e.getValue());
        }

        if (omitted) {
            warnings.add("Some unmapped columns were too large to keep with this record.");
        }

        if (kept.isEmpty()) {
            return null;
        }

        try {
            return JSON.writeValueAsString(kept);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not keep the source columns.", e);
        }
    }

    // Company rows looked up by exact normalised company name, or - only when
    // the name finds nothing - by exact website domain. Rows that disagree with
    // each other are not attached to anyone.
    private static final class CompanyIndex {

        private record Entry(Map<ProspectField, String> values, Map<String, String> extra) {
        }

        private record Lookup(Map<ProspectField, String> values, Map<String, String> extra, boolean ambiguous) {
        }

        private static final Lookup NONE = new Lookup(null, Map.of(), false);

        private final Map<String, List<Entry>> byName = new HashMap<>();
        private final Map<String, List<Entry>> byDomain = new HashMap<>();

        CompanyIndex(SpreadsheetReader.Sheet sheet, Map<ProspectField, Integer> mapping) {

            if (!mapping.containsKey(ProspectField.COMPANY_NAME)
                    && !mapping.containsKey(ProspectField.COMPANY_WEBSITE)) {
                throw new IllegalArgumentException("Map the company name or website column of the company sheet.");
            }

            for (SpreadsheetReader.Row row : sheet.rows()) {
                Map<ProspectField, String> values = new EnumMap<>(ProspectField.class);
                mapping.forEach((field, column) -> {
                    String v = row.cell(column);
                    if (v != null) {
                        values.put(field, clean(field, v));
                    }
                });
                Entry entry = new Entry(values, unmapped(sheet.headers(), row, mapping.values()));
                add(byName, ProspectNormalizer.company(values.get(ProspectField.COMPANY_NAME)), entry);
                add(byDomain, domain(values.get(ProspectField.COMPANY_WEBSITE)), entry);
            }
        }

        private static void add(Map<String, List<Entry>> map, String key, Entry entry) {
            if (key != null) {
                map.computeIfAbsent(key, k -> new ArrayList<>()).add(entry);
            }
        }

        Lookup find(Map<ProspectField, String> contact) {

            String name = ProspectNormalizer.company(contact.get(ProspectField.COMPANY_NAME));
            List<Entry> entries = name == null ? null : byName.get(name);

            if (entries == null) {
                String domain = domain(contact.get(ProspectField.COMPANY_WEBSITE));
                entries = domain == null ? null : byDomain.get(domain);
            }

            if (entries == null) {
                return NONE;
            }

            Entry first = entries.get(0);
            boolean conflicting = entries.stream().anyMatch(e -> !e.values().equals(first.values()));

            return conflicting ? new Lookup(null, Map.of(), true) : new Lookup(first.values(), first.extra(), false);
        }

        private static String domain(String website) {
            if (website == null) {
                return null;
            }
            String d = website.trim().toLowerCase(java.util.Locale.ROOT)
                    .replaceFirst("^[a-z]+://", "").replaceFirst("^www\\.", "").replaceFirst("[/?#].*$", "");
            return d.contains(".") ? d : null;
        }
    }
}
