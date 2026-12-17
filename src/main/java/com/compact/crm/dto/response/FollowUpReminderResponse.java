package com.compact.crm.dto.response;

import java.time.LocalDateTime;

// One follow-up as the WhatsApp Messages "Follow-up Reminders from CRM" tab needs
// it - a deliberately small projection, never the FollowUp entity (which carries
// the whole Lead, Opportunity and employees).
//
//   companyName     Lead.companyName (the follow-up's own lead, else its opportunity's)
//   contactName     paired with the phone below, never mixed from two records:
//                   the opportunity's contact when its own phone is used, otherwise
//                   the lead's contact
//   contactPhone    Opportunity.contactPhone, else Lead.phone; null when neither is set
//   scheduledDate   FollowUp.scheduledDate
//   status          FollowUp.status (PENDING / COMPLETED / MISSED / CANCELLED)
//   activityType    FollowUp.activityType name
//   remarks         FollowUp.remarks - the EMPLOYEE'S internal note / next action.
//                   Shown for context only; it is never put into a customer message.
//   opportunityId / opportunityTitle / opportunityStage  when the follow-up is on an Opportunity
//   eligible        false when the follow-up cannot be messaged; ineligibleReason says why.
//                   Only PENDING follow-ups with a phone number are eligible. The opt-out
//                   check is separate (the existing consent lookup, per number).
public record FollowUpReminderResponse(
        Long id,
        String companyName,
        String contactName,
        String contactPhone,
        LocalDateTime scheduledDate,
        String status,
        String activityType,
        String remarks,
        Long opportunityId,
        String opportunityTitle,
        String opportunityStage,
        boolean eligible,
        String ineligibleReason
) {
}
