package com.compact.crm.dto.request;

import lombok.Getter;
import lombok.Setter;

import java.util.List;

// POST /api/whatsapp-messages/followups/lookup - re-read specific follow-ups (the
// ones an employee selected), at most 200 at a time.
@Getter
@Setter
public class FollowUpReminderLookupRequest {
    private List<Long> ids;
}
