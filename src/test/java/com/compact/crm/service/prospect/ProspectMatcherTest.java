package com.compact.crm.service.prospect;

import com.compact.crm.entity.Prospect;
import org.junit.jupiter.api.Test;

import java.util.function.Consumer;

import static com.compact.crm.service.prospect.ProspectMatcher.Level.CONFIRMED;
import static com.compact.crm.service.prospect.ProspectMatcher.Level.POSSIBLE;
import static org.assertj.core.api.Assertions.assertThat;

// The duplicate policy and the comparison keys.
class ProspectMatcherTest {

    private static ProspectMatcher.Contact contact(long id, String name, Consumer<Prospect> setup) {
        Prospect p = new Prospect();
        p.setFullName(name);
        setup.accept(p);
        p.refreshKeys();
        return ProspectMatcher.Contact.of(ProspectMatcher.Source.PROSPECT, id, p);
    }

    private static ProspectMatcher.Level level(ProspectMatcher.Contact a, ProspectMatcher.Contact b) {
        return ProspectMatcher.compare(a, b).map(ProspectMatcher.Match::level).orElse(null);
    }

    @Test
    void sameLinkedinProfile_isConfirmed_unlessTheNameDiffers() {

        var a = contact(1, "Asha Rao", p -> p.setLinkedinUrl("http://www.linkedin.com/in/Asha-Rao/?trk=x"));
        var same = contact(2, "Rao Asha", p -> p.setLinkedinUrl("https://linkedin.com/in/asha-rao"));
        var other = contact(3, "Vikram Shah", p -> p.setLinkedinUrl("https://linkedin.com/in/asha-rao"));

        assertThat(level(a, same)).isEqualTo(CONFIRMED);
        assertThat(level(a, other)).isEqualTo(POSSIBLE);
    }

    @Test
    void sameEmail_needsACompatibleName_toBeConfirmed() {

        var a = contact(1, "Asha Rao", p -> p.setEmail("Info@Acme.com "));
        var middleName = contact(2, "Asha K Rao", p -> p.setEmail("info@acme.com"));
        var colleague = contact(3, "Vikram Shah", p -> p.setEmail("info@acme.com"));
        var firstNameOnly = contact(4, "Asha", p -> p.setEmail("info@acme.com"));

        assertThat(level(a, middleName)).isEqualTo(CONFIRMED);
        assertThat(level(a, colleague)).isEqualTo(POSSIBLE);
        assertThat(level(a, firstNameOnly)).isEqualTo(POSSIBLE);
    }

    @Test
    void sameEmailAndName_butTwoDifferentProfiles_isOnlyPossible() {
        var a = contact(1, "Asha Rao", p -> {
            p.setEmail("a@acme.com");
            p.setLinkedinUrl("linkedin.com/in/one");
        });
        var b = contact(2, "Asha Rao", p -> {
            p.setEmail("a@acme.com");
            p.setLinkedinUrl("https://linkedin.com/in/two");
        });
        assertThat(level(a, b)).isEqualTo(POSSIBLE);
    }

    @Test
    void secondaryEmail_nameWithCompany_andPersonalPhone_arePossibleOnly() {

        var base = contact(1, "Asha Rao", p -> {
            p.setEmail("a@acme.com");
            p.setCompanyName("Acme");
            p.setWorkPhone("+91 98765 43210");
        });

        assertThat(level(base, contact(2, "Z Q", p -> p.setSecondaryEmail("a@acme.com")))).isEqualTo(POSSIBLE);
        assertThat(level(base, contact(3, "Asha Rao", p -> p.setCompanyName(" ACME ")))).isEqualTo(POSSIBLE);
        assertThat(level(base, contact(4, "Z Q", p -> p.setMobilePhone("09876543210")))).isEqualTo(POSSIBLE);
        assertThat(level(base, contact(5, "Z Q", p -> p.setCompanyName("Acme")))).isNull();
        assertThat(level(base, contact(6, "Asha Rao", p -> p.setCompanyName("Beta")))).isNull();
    }

    @Test
    void aCompanyPhone_neverIdentifiesAPerson() {

        var a = contact(1, "Asha Rao", p -> {
            p.setCompanyName("Acme");
            p.setCompanyPhone("022 4000 1000");
            // the switchboard repeated in the direct-phone column
            p.setWorkPhone("+91 22 4000 1000");
        });
        var b = contact(2, "Vikram Shah", p -> {
            p.setCompanyName("Acme");
            p.setCompanyPhone("022 4000 1000");
            p.setWorkPhone("02240001000");
        });

        assertThat(a.phoneKeys()).isEmpty();
        assertThat(level(a, b)).isNull();
    }

    @Test
    void identicalRowsWithoutEmailOrLinkedin_areConfirmed_onlyWithEnoughData() {

        Consumer<Prospect> full = p -> {
            p.setCompanyName("Acme");
            p.setJobTitle("Facility Manager");
        };
        assertThat(level(contact(1, "Asha Rao", full), contact(2, "Asha Rao", full))).isEqualTo(CONFIRMED);

        Consumer<Prospect> thin = p -> p.setCompanyName("Acme");
        assertThat(level(contact(1, "Asha Rao", thin), contact(2, "Asha Rao", thin))).isEqualTo(POSSIBLE);
    }

    @Test
    void aCrmRecordWithTheSameEmailAndName_isConfirmed() {
        var incoming = contact(1, "Asha Rao", p -> p.setEmail("a@acme.com"));
        var lead = ProspectMatcher.Contact.crm(ProspectMatcher.Source.LEAD, 7, "Asha Rao", "Acme", null,
                "A@acme.com", null, "9876543210", null);
        assertThat(level(incoming, lead)).isEqualTo(CONFIRMED);
    }

    @Test
    void leadPhone_acceptsOnlyIndianFormats_andNeverGuesses() {
        assertThat(ProspectNormalizer.leadPhone("+91 98765 43210")).isEqualTo("9876543210");
        assertThat(ProspectNormalizer.leadPhone("919876543210")).isEqualTo("9876543210");
        assertThat(ProspectNormalizer.leadPhone("098765-43210")).isEqualTo("9876543210");
        assertThat(ProspectNormalizer.leadPhone("+1 415 555 0100")).isNull();
        assertThat(ProspectNormalizer.leadPhone("98765")).isNull();
        assertThat(ProspectNormalizer.leadPhone("9876543210 / 9876543211")).isNull();
        assertThat(ProspectNormalizer.leadPhone("98******10")).isNull();
    }

    @Test
    void identityKeys_ignoreNameOrder_soOneLockCoversBothSpellings() {
        assertThat(contact(1, "Asha Rao", p -> p.setCompanyName("Acme")).identityKeys())
                .isEqualTo(contact(2, "Rao, Asha", p -> p.setCompanyName("ACME")).identityKeys());
    }
}
