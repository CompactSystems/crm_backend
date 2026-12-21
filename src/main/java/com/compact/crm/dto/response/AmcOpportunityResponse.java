package com.compact.crm.dto.response;

import java.time.LocalDate;
import java.util.List;

// One AMC Opportunity as the WhatsApp Messages page needs it - a deliberately
// small projection, never the Opportunity entity (which carries the whole Lead,
// follow-ups, value, lost reasons, ...).
//
//   reference    the Opportunity's title, the CRM's own label for it
//   contactName / contactPhone / contactEmail  the Opportunity's own contact
//                details (Opportunity.contactPerson / contactPhone / contactEmail)
//   companyName  Lead.companyName
//   amcFrom / amcTo  Opportunity.amcFromDate / amcToDate (calendar dates, yyyy-mm-dd)
//   products     names of the Opportunity's products (batteries are not included)
public record AmcOpportunityResponse(
        Long id,
        String reference,
        String companyName,
        String contactName,
        String contactPhone,
        String contactEmail,
        LocalDate amcFrom,
        LocalDate amcTo,
        List<String> products,
        String stage
) {
}
