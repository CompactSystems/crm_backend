package com.compact.crm.service.prospect;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// Comparison keys for duplicate detection. They never replace the stored display
// value. Every method returns null for "nothing comparable".
public final class ProspectNormalizer {

    private static final Pattern EMAIL = Pattern.compile("^[^@\\s,;<>*]+@[^@\\s,;<>*]+\\.[^@\\s,;<>*]+$");
    // linkedin.com/in/<slug> or /pub/<slug...>; query, fragment and trailing slash ignored
    private static final Pattern LINKEDIN = Pattern.compile(
            "(?:^|//|\\.)linkedin\\.com/(in|pub)/([^?#\\s]+)", Pattern.CASE_INSENSITIVE);
    private static final String PHONE_CHARACTERS = "[+()\\d\\s./-]+";

    private ProspectNormalizer() {
    }

    public static boolean isValidEmail(String value) {
        return value != null && EMAIL.matcher(value.trim()).matches();
    }

    public static String email(String value) {
        return isValidEmail(value) ? value.trim().toLowerCase(Locale.ROOT) : null;
    }

    public static String linkedin(String url) {

        if (url == null) {
            return null;
        }

        Matcher m = LINKEDIN.matcher(url.trim());

        if (!m.find()) {
            return null;
        }

        String slug = m.group(2).toLowerCase(Locale.ROOT).replaceAll("/+$", "");

        return slug.isEmpty() ? null : m.group(1).toLowerCase(Locale.ROOT) + "/" + slug;
    }

    // The last 10 digits (so +91 / 0 prefixes match). Null for short, masked
    // ("98******10") or textual values.
    public static String phone(String value) {

        if (value == null || !value.trim().matches(PHONE_CHARACTERS)) {
            return null;
        }

        String digits = value.replaceAll("\\D", "");

        if (digits.length() < 8 || digits.length() > 15) {
            return null;
        }

        return digits.length() > 10 ? digits.substring(digits.length() - 10) : digits;
    }

    public static String personalPhone(String value, String companyPhone) {
        String key = phone(value);
        return key != null && key.equals(phone(companyPhone)) ? null : key;
    }

    // A number the Lead form accepts (exactly 10 digits), from an Indian-format
    // value: 10 digits, optionally prefixed by +91, 91 or 0. Anything else -
    // including another country's code - gives null; no digits are guessed.
    public static String leadPhone(String value) {

        if (value == null || !value.trim().matches(PHONE_CHARACTERS)) {
            return null;
        }

        String trimmed = value.trim();
        String digits = trimmed.replaceAll("\\D", "");

        if (trimmed.startsWith("+")) {
            return digits.length() == 12 && digits.startsWith("91") ? digits.substring(2) : null;
        }

        if (digits.length() == 12 && digits.startsWith("91")) {
            return digits.substring(2);
        }

        if (digits.length() == 11 && digits.startsWith("0")) {
            return digits.substring(1);
        }

        return digits.length() == 10 ? digits : null;
    }

    public static String name(String value) {

        if (value == null) {
            return null;
        }

        String key = value.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{M}\\p{N}]+", " ").trim();

        return key.isEmpty() ? null : truncate(key, 255);
    }

    // Lower-case with single spaces - the same shape lower(trim(...)) gives for
    // the stored company names of Leads and Customers.
    public static String company(String value) {

        if (value == null) {
            return null;
        }

        String key = value.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);

        return key.isEmpty() ? null : truncate(key, 255);
    }

    private static String truncate(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }
}
