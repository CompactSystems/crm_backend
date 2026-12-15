package com.compact.crm.service;

import java.net.URI;
import java.util.Locale;
import java.util.Optional;

// The default Customer Feedback Survey link. It goes to customers, so it must
// be a Google Forms RESPONDER link - never the editor link, which would send
// the customer to a sign-in/permission wall (or, for someone with edit access,
// into the form's editor).
//
//   accepted   https://forms.gle/<id>
//              https://docs.google.com/forms/d/e/<id>/viewform[?...]
//   refused    anything not https, other hosts, .../forms/d/<id>/edit, links
//              with credentials, whitespace, or longer than 2000 characters
public final class SurveyUrlValidator {

    private SurveyUrlValidator() {
    }

    /** The reason the value cannot be used, or empty when it is a usable responder link. */
    public static Optional<String> problem(String value) {

        if (value == null || value.isBlank()) {
            return Optional.of("No survey link is configured.");
        }

        String url = value.strip();

        if (url.length() > 2000 || url.chars().anyMatch(Character::isWhitespace)) {
            return Optional.of("The survey link is not a single valid web address.");
        }

        URI uri;

        try {
            uri = new URI(url);
        } catch (Exception e) {
            return Optional.of("The survey link is not a valid web address.");
        }

        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null) {
            return Optional.of("The survey link must be an https:// Google Forms link.");
        }

        String host = uri.getHost().toLowerCase(Locale.ROOT);
        String path = uri.getPath() == null ? "" : uri.getPath();

        if (host.equals("forms.gle")) {
            return path.length() > 1 ? Optional.empty() : Optional.of("The forms.gle link is incomplete.");
        }

        if (host.equals("docs.google.com") && path.startsWith("/forms/")) {

            if (path.endsWith("/edit") || path.contains("/edit/")) {
                return Optional.of("This is the form's editor link. Use the responder link (Send > Link) "
                        + "that ends in /viewform, or the short forms.gle link.");
            }

            if (path.startsWith("/forms/d/e/") && path.endsWith("/viewform")) {
                return Optional.empty();
            }

            return Optional.of("Use the responder link that looks like "
                    + "https://docs.google.com/forms/d/e/.../viewform, or the short forms.gle link.");
        }

        return Optional.of("The survey link must be a Google Forms link (docs.google.com/forms or forms.gle).");
    }
}
