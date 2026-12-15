package com.compact.crm.dto.request;

import lombok.Getter;
import lombok.Setter;

import java.util.List;

// POST /api/whatsapp-messages/amc-opportunities/lookup - re-read specific AMC
// Opportunities (the ones an employee selected), at most 200 at a time.
@Getter
@Setter
public class AmcOpportunityLookupRequest {
    private List<Long> ids;
}
