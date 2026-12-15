package com.compact.crm.dto.response;

// GET /api/whatsapp-messages/config - settings for the WhatsApp Messages page.
//   surveyUrl         the configured default Customer Feedback Survey link
//                     (crm.whatsapp.survey-url / CRM_WHATSAPP_SURVEY_URL), or ""
//                     when none is configured. Only a customer-facing link is
//                     ever returned; an unusable value is reported as not
//                     configured, with surveyUrlProblem saying why.
//   surveyUrlProblem  why a configured value was rejected, or null
//   amcSourceName     the CRM employee whose Opportunities are the AMC list
public record WhatsAppMessagesConfigResponse(String surveyUrl, String surveyUrlProblem, String amcSourceName) {
}
