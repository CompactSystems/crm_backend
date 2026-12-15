package com.compact.crm.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SurveyUrlValidatorTest {

    private static boolean usable(String url) {
        return SurveyUrlValidator.problem(url).isEmpty();
    }

    @Test
    void acceptsTheCustomerFacingGoogleFormsLinks() {
        assertThat(usable("https://forms.gle/AbC123xyz")).isTrue();
        assertThat(usable("https://docs.google.com/forms/d/e/1FAIpQLSdExample/viewform")).isTrue();
        assertThat(usable("  https://docs.google.com/forms/d/e/1FAIpQLSdExample/viewform?usp=sf_link ")).isTrue();
    }

    @Test
    void refusesAMissingValue() {
        assertThat(SurveyUrlValidator.problem(null)).isPresent();
        assertThat(SurveyUrlValidator.problem("")).isPresent();
        assertThat(SurveyUrlValidator.problem("   ")).isPresent();
    }

    @Test
    void refusesTheEditorLink() {
        assertThat(SurveyUrlValidator.problem("https://docs.google.com/forms/d/1FAIpQLSdExample/edit").orElse(""))
                .contains("editor link");
        assertThat(usable("https://docs.google.com/forms/d/e/1FAIpQLSdExample/edit")).isFalse();
    }

    @Test
    void refusesAnythingThatIsNotAnHttpsGoogleFormsLink() {
        assertThat(usable("http://forms.gle/abc")).isFalse();
        assertThat(usable("ftp://forms.gle/abc")).isFalse();
        assertThat(usable("javascript:alert(1)")).isFalse();
        assertThat(usable("https://example.com/forms/d/e/x/viewform")).isFalse();
        assertThat(usable("https://forms.gle.evil.com/abc")).isFalse();
        assertThat(usable("https://forms.gle@evil.com/abc")).isFalse();
        assertThat(usable("https://user:pw@forms.gle/abc")).isFalse();
        assertThat(usable("https://forms.gle/")).isFalse();
        assertThat(usable("https://docs.google.com/document/d/abc/edit")).isFalse();
        assertThat(usable("not a url")).isFalse();
        assertThat(usable("https://forms.gle/a b")).isFalse();
    }
}
