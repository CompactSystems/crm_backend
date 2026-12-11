package com.compact.crm.dto.response;

import java.util.List;

// Consent status of the numbers that were asked about, and nothing more: no
// names, source, evidence, dates or history.
//   phone   the number in canonical "+<digits>" form; an UNSUPPORTED entry
//           echoes what was sent
//   status  OPTED_IN / OPTED_OUT  as recorded
//           UNKNOWN               no record - NOT consent
//           UNSUPPORTED           cannot be matched reliably, so not checked
public record WhatsAppConsentLookupResponse(List<Result> results) {

    public enum Status { OPTED_IN, OPTED_OUT, UNKNOWN, UNSUPPORTED }

    public record Result(String phone, Status status) {
    }
}
