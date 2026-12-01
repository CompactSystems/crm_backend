package com.compact.crm.service.prospect;

import com.compact.crm.entity.Prospect;
import com.compact.crm.repository.ProspectRepository;
import com.compact.crm.specification.ProspectSpecifications;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

// Loads, in batches of identifiers, every existing record that could match one
// of the given contacts. Read-only. The comparison itself is ProspectMatcher.
// Leads, customers and opportunity contacts are queried here so their own
// repositories stay unchanged.
@Service
@RequiredArgsConstructor
public class ProspectCandidateLoader {

    private static final int CHUNK = 500;

    private final ProspectRepository prospectRepository;
    private final EntityManager entityManager;

    private record Keys(Set<String> emails, Set<String> linkedins, Set<String> phones, Set<String> companies) {

        static Keys of(Collection<ProspectMatcher.Contact> contacts) {
            Keys keys = new Keys(new TreeSet<>(), new TreeSet<>(), new TreeSet<>(), new TreeSet<>());
            for (ProspectMatcher.Contact c : contacts) {
                if (c.emailKey() != null) {
                    keys.emails.add(c.emailKey());
                }
                if (c.secondaryEmailKey() != null) {
                    keys.emails.add(c.secondaryEmailKey());
                }
                if (c.linkedinKey() != null) {
                    keys.linkedins.add(c.linkedinKey());
                }
                keys.phones.addAll(c.phoneKeys());
                // a company on its own matches nobody - only with a name
                if (c.companyKey() != null && c.nameKey() != null) {
                    keys.companies.add(c.companyKey());
                }
            }
            return keys;
        }
    }

    // Existing prospects only.
    public List<ProspectMatcher.Contact> prospects(Collection<ProspectMatcher.Contact> incoming) {

        Keys keys = Keys.of(incoming);
        Map<Long, Prospect> found = byIdentifiers(keys);

        chunked(keys.companies, prospectRepository::findByCompanyKeys).forEach(p -> found.put(p.getId(), p));

        return contacts(found);
    }

    // Existing prospects that could match ONE contact (the check made while a
    // row is saved). Same result as prospects(), but at that company it loads
    // only people whose name has every word of this one - not the whole company,
    // which made importing many rows for one company slow down quadratically.
    // That loses nothing: ProspectMatcher.Index compares two contacts by name and
    // company only when their names consist of the same words.
    public List<ProspectMatcher.Contact> prospectsForSave(ProspectMatcher.Contact incoming) {

        Keys keys = Keys.of(List.of(incoming));
        Map<Long, Prospect> found = byIdentifiers(keys);

        if (incoming.companyKey() != null && incoming.nameKey() != null) {
            prospectRepository
                    .findAll(ProspectSpecifications.sameNameAtCompany(incoming.companyKey(), incoming.nameKey()))
                    .forEach(p -> found.put(p.getId(), p));
        }

        return contacts(found);
    }

    private Map<Long, Prospect> byIdentifiers(Keys keys) {

        Map<Long, Prospect> found = new LinkedHashMap<>();

        chunked(keys.emails, prospectRepository::findByEmailKeys).forEach(p -> found.put(p.getId(), p));
        chunked(keys.linkedins, prospectRepository::findByLinkedinKeys).forEach(p -> found.put(p.getId(), p));
        chunked(keys.phones, prospectRepository::findByPhoneKeys).forEach(p -> found.put(p.getId(), p));

        return found;
    }

    private static List<ProspectMatcher.Contact> contacts(Map<Long, Prospect> prospects) {
        return prospects.values().stream()
                .map(p -> ProspectMatcher.Contact.of(ProspectMatcher.Source.PROSPECT, p.getId(), p))
                .toList();
    }

    // Leads, customers and opportunity contacts.
    public List<ProspectMatcher.Contact> crm(Collection<ProspectMatcher.Contact> incoming) {

        Keys keys = Keys.of(incoming);
        List<ProspectMatcher.Contact> out = new ArrayList<>();

        out.addAll(records(ProspectMatcher.Source.LEAD,
                "SELECT l.id, l.contactPerson, l.companyName, l.designation, l.email, l.secondaryEmail, "
                        + "l.phone, l.alternatePhone FROM Lead l WHERE ",
                "l", keys));
        out.addAll(records(ProspectMatcher.Source.CUSTOMER,
                "SELECT c.id, c.contactPerson, c.companyName, c.designation, c.email, c.secondaryEmail, "
                        + "c.phone, c.alternatePhone FROM Customer c WHERE ",
                "c", keys));
        out.addAll(opportunityContacts(keys));

        return out;
    }

    private List<ProspectMatcher.Contact> records(
            ProspectMatcher.Source source, String select, String alias, Keys keys) {

        Map<Long, Object[]> rows = new LinkedHashMap<>();

        query(rows, select + "lower(trim(" + alias + ".email)) IN :keys OR lower(trim(" + alias
                + ".secondaryEmail)) IN :keys", keys.emails);
        query(rows, select + alias + ".phone IN :keys OR " + alias + ".alternatePhone IN :keys", keys.phones);
        query(rows, select + "lower(trim(" + alias + ".companyName)) IN :keys", keys.companies);

        return rows.values().stream()
                .map(r -> ProspectMatcher.Contact.crm(source, (Long) r[0], (String) r[1], (String) r[2],
                        (String) r[3], (String) r[4], (String) r[5], (String) r[6], (String) r[7]))
                .toList();
    }

    private List<ProspectMatcher.Contact> opportunityContacts(Keys keys) {

        Map<Long, Object[]> rows = new LinkedHashMap<>();
        String select = "SELECT o.id, o.contactPerson, l.companyName, o.contactEmail, o.contactPhone "
                + "FROM Opportunity o LEFT JOIN o.lead l WHERE ";

        query(rows, select + "lower(trim(o.contactEmail)) IN :keys", keys.emails);
        query(rows, select + "o.contactPhone IN :keys", keys.phones);

        return rows.values().stream()
                .map(r -> ProspectMatcher.Contact.crm(ProspectMatcher.Source.OPPORTUNITY, (Long) r[0],
                        (String) r[1], (String) r[2], null, (String) r[3], null, (String) r[4], null))
                .toList();
    }

    private void query(Map<Long, Object[]> into, String jpql, Set<String> keys) {
        chunked(keys, chunk -> entityManager.createQuery(jpql, Object[].class)
                .setParameter("keys", chunk)
                .getResultList())
                .forEach(r -> into.put((Long) r[0], r));
    }

    private static <T> List<T> chunked(Set<String> keys, Function<List<String>, List<T>> load) {

        List<String> all = List.copyOf(keys);
        List<T> out = new ArrayList<>();

        for (int i = 0; i < all.size(); i += CHUNK) {
            out.addAll(load.apply(all.subList(i, Math.min(all.size(), i + CHUNK))));
        }

        return out;
    }
}
