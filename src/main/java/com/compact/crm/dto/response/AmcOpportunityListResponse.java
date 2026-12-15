package com.compact.crm.dto.response;

import java.util.List;

// GET /api/whatsapp-messages/amc-opportunities and its by-ids lookup.
//   sourceAvailable  false when the AMC source employee could not be resolved
//                    (not configured / not found / name matches several); then
//                    content is empty and sourceMessage says why.
//   sourceName       the configured source employee's name (or the name that
//                    was looked for), for display
//   missingIds       (by-ids only) ids asked for that are not AMC Opportunities
//                    of the source employee any more - deleted, reassigned, or
//                    never theirs. Never distinguishes between those cases.
public record AmcOpportunityListResponse(
        boolean sourceAvailable,
        String sourceName,
        String sourceMessage,
        List<AmcOpportunityResponse> content,
        List<Long> missingIds,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
