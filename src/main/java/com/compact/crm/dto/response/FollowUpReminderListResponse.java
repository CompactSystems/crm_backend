package com.compact.crm.dto.response;

import java.util.List;

// GET /api/whatsapp-messages/followups and its by-ids lookup.
//   missingIds  (by-ids only) ids asked for that are not visible to the caller any
//               more - deleted, or outside their follow-up / WhatsApp scope. Never
//               distinguishes between those cases.
public record FollowUpReminderListResponse(
        List<FollowUpReminderResponse> content,
        List<Long> missingIds,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
