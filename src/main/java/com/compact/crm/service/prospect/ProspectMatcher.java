package com.compact.crm.service.prospect;

import com.compact.crm.entity.Prospect;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

// The duplicate policy, in one place (pure - no database access).
//
//  CONFIRMED: the same LinkedIn profile and a compatible name; the same primary
//    e-mail and a compatible name; or two prospect rows with neither e-mail nor
//    LinkedIn that are identical in name, company, job title and phone.
//  POSSIBLE (a person decides): the same LinkedIn or e-mail but a different name
//    (or the same e-mail but different LinkedIn profiles); a match through a
//    secondary e-mail; the same name and company; the same direct / mobile phone.
//
// A company phone never matches anyone (Prospect.refreshKeys drops it from the
// personal numbers, and Lead / Customer company numbers are not compared).
public final class ProspectMatcher {

    public enum Level {
        POSSIBLE, CONFIRMED
    }

    public enum Source {
        FILE_ROW, PROSPECT, LEAD, CUSTOMER, OPPORTUNITY
    }

    // A contact to compare against. id is the record id, or the file row number.
    public record Contact(Source source, long id, String name, String company, String email, String jobTitle,
                          String nameKey, String companyKey, String emailKey, String secondaryEmailKey,
                          String linkedinKey, Set<String> phoneKeys) {

        public static Contact of(Source source, long id, Prospect p) {
            return new Contact(source, id, p.getFullName(), p.getCompanyName(), p.getEmail(), p.getJobTitle(),
                    p.getNameKey(), p.getCompanyKey(), p.getEmailKey(), p.getSecondaryEmailKey(),
                    p.getLinkedinKey(), phones(p.getWorkPhoneKey(), p.getMobilePhoneKey()));
        }

        // A Lead / Customer / Opportunity contact (no LinkedIn field there).
        public static Contact crm(Source source, long id, String name, String company, String jobTitle,
                                  String email, String secondaryEmail, String phone, String alternatePhone) {
            return new Contact(source, id, name, company, email, jobTitle,
                    ProspectNormalizer.name(name), ProspectNormalizer.company(company),
                    ProspectNormalizer.email(email), ProspectNormalizer.email(secondaryEmail), null,
                    phones(ProspectNormalizer.phone(phone), ProspectNormalizer.phone(alternatePhone)));
        }

        private static Set<String> phones(String... keys) {
            Set<String> set = new LinkedHashSet<>();
            Arrays.stream(keys).filter(Objects::nonNull).forEach(set::add);
            return set;
        }

        // The lookup / lock keys of everything that could match this contact.
        public Set<String> identityKeys() {
            Set<String> keys = new TreeSet<>();
            if (emailKey != null) {
                keys.add("e:" + emailKey);
            }
            if (secondaryEmailKey != null) {
                keys.add("e:" + secondaryEmailKey);
            }
            if (linkedinKey != null) {
                keys.add("l:" + linkedinKey);
            }
            phoneKeys.forEach(p -> keys.add("p:" + p));
            if (nameKey != null && companyKey != null) {
                // word order does not matter ("Rao Asha" = "Asha Rao")
                keys.add("n:" + String.join(" ", new TreeSet<>(Arrays.asList(nameKey.split(" ")))) + "|" + companyKey);
            }
            return keys;
        }
    }

    public record Match(Level level, String reason, Contact with) {
    }

    private ProspectMatcher() {
    }

    // The same words in any order, or one name contains all of the other's
    // words (a middle name), with at least two words in common.
    static boolean namesCompatible(String a, String b) {

        if (a == null || b == null) {
            return false;
        }

        Set<String> x = new HashSet<>(Arrays.asList(a.split(" ")));
        Set<String> y = new HashSet<>(Arrays.asList(b.split(" ")));

        if (x.equals(y)) {
            return true;
        }

        Set<String> smaller = x.size() <= y.size() ? x : y;
        Set<String> larger = smaller == x ? y : x;

        return smaller.size() >= 2 && larger.containsAll(smaller);
    }

    private static boolean equal(String a, String b) {
        return a != null && a.equals(b);
    }

    public static Optional<Match> compare(Contact incoming, Contact other) {

        boolean sameName = namesCompatible(incoming.nameKey(), other.nameKey());
        boolean differentProfiles = incoming.linkedinKey() != null && other.linkedinKey() != null
                && !incoming.linkedinKey().equals(other.linkedinKey());

        if (equal(incoming.linkedinKey(), other.linkedinKey())) {
            return sameName
                    ? match(Level.CONFIRMED, "Same LinkedIn profile and name", other)
                    : match(Level.POSSIBLE, "Same LinkedIn profile but a different name", other);
        }

        if (equal(incoming.emailKey(), other.emailKey())) {
            if (!sameName) {
                return match(Level.POSSIBLE, "Same email address but a different name (it may be shared)", other);
            }
            return differentProfiles
                    ? match(Level.POSSIBLE, "Same email and name but different LinkedIn profiles", other)
                    : match(Level.CONFIRMED, "Same email address and name", other);
        }

        if (identicalWithoutIdentifiers(incoming, other)) {
            return match(Level.CONFIRMED, "Identical record without email or LinkedIn", other);
        }

        if (equal(incoming.emailKey(), other.secondaryEmailKey())
                || equal(incoming.secondaryEmailKey(), other.emailKey())
                || equal(incoming.secondaryEmailKey(), other.secondaryEmailKey())) {
            return match(Level.POSSIBLE, "A secondary email address matches", other);
        }

        if (sameName && equal(incoming.companyKey(), other.companyKey())) {
            return match(Level.POSSIBLE, "Same name and company", other);
        }

        if (incoming.phoneKeys().stream().anyMatch(other.phoneKeys()::contains)) {
            return match(Level.POSSIBLE, "Same direct or mobile phone number", other);
        }

        return Optional.empty();
    }

    // Only between prospect records, and only with enough data to mean something:
    // name, company, and a job title or phone.
    private static boolean identicalWithoutIdentifiers(Contact a, Contact b) {
        return (b.source() == Source.PROSPECT || b.source() == Source.FILE_ROW)
                && a.emailKey() == null && b.emailKey() == null
                && a.linkedinKey() == null && b.linkedinKey() == null
                && equal(a.nameKey(), b.nameKey())
                && equal(a.companyKey(), b.companyKey())
                && Objects.equals(ProspectNormalizer.name(a.jobTitle()), ProspectNormalizer.name(b.jobTitle()))
                && a.phoneKeys().equals(b.phoneKeys())
                && (ProspectNormalizer.name(a.jobTitle()) != null || !a.phoneKeys().isEmpty());
    }

    private static Optional<Match> match(Level level, String reason, Contact with) {
        return Optional.of(new Match(level, reason, with));
    }

    // Contacts indexed by identity key, so a row is only compared with contacts
    // that share something with it.
    public static final class Index {

        private final Map<String, List<Contact>> byKey = new HashMap<>();

        public void add(Contact contact) {
            contact.identityKeys().forEach(k -> byKey.computeIfAbsent(k, x -> new ArrayList<>()).add(contact));
        }

        // Strongest first.
        public List<Match> matches(Contact incoming) {

            Set<Contact> candidates = new LinkedHashSet<>();
            incoming.identityKeys().forEach(k -> candidates.addAll(byKey.getOrDefault(k, List.of())));

            return candidates.stream()
                    .map(c -> compare(incoming, c))
                    .flatMap(Optional::stream)
                    .sorted(Comparator.comparing(Match::level).reversed()
                            .thenComparing(m -> m.with().source())
                            .thenComparingLong(m -> m.with().id()))
                    .toList();
        }
    }
}
