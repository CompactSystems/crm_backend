package com.compact.crm.dto.request;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

// Numbers to check for WhatsApp consent, each in international form
// ("+919876543210"). Nothing else is accepted or needed.
//
// Deliberately no Bean Validation annotations: GlobalExceptionHandler prints
// the whole MethodArgumentNotValidException, rejected values included, which
// would put phone numbers in the server log. WhatsAppConsentService.lookup
// checks the limits and throws messages that contain no numbers.
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class WhatsAppConsentLookupRequest {

    private List<String> phones;
}
