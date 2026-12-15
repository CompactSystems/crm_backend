package com.compact.crm.controller;

import com.compact.crm.dto.request.AmcOpportunityLookupRequest;
import com.compact.crm.dto.response.AmcOpportunityListResponse;
import com.compact.crm.dto.response.WhatsAppMessagesConfigResponse;
import com.compact.crm.service.AmcOpportunityService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

// Data for the WhatsApp Messages page (manual Click to Chat). Everything here
// needs WHATSAPP_SEND, checked in AmcOpportunityService, and is read-only.
//   GET  /config                       default survey link, AMC source name
//   GET  /amc-opportunities            AMC Opportunities (search + paging)
//   POST /amc-opportunities/lookup     the current state of chosen ones
@RestController
@RequestMapping("/api/whatsapp-messages")
@RequiredArgsConstructor
public class WhatsAppMessagesController {

    private final AmcOpportunityService amcOpportunityService;

    @GetMapping("/config")
    public WhatsAppMessagesConfigResponse config() {
        return amcOpportunityService.config();
    }

    @GetMapping("/amc-opportunities")
    public AmcOpportunityListResponse amcOpportunities(
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size) {
        return amcOpportunityService.search(search, page, size);
    }

    // POST so the ids travel in the body.
    @PostMapping("/amc-opportunities/lookup")
    public AmcOpportunityListResponse lookup(@RequestBody AmcOpportunityLookupRequest request) {
        return amcOpportunityService.lookup(request.getIds());
    }
}
