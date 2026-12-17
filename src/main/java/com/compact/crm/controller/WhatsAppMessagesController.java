package com.compact.crm.controller;

import com.compact.crm.dto.request.AmcOpportunityLookupRequest;
import com.compact.crm.dto.request.FollowUpReminderLookupRequest;
import com.compact.crm.dto.response.AmcOpportunityListResponse;
import com.compact.crm.dto.response.FollowUpReminderListResponse;
import com.compact.crm.dto.response.WhatsAppMessagesConfigResponse;
import com.compact.crm.service.FollowUpReminderService;
import com.compact.crm.service.AmcOpportunityService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

// Data for the WhatsApp Messages page (manual Click to Chat). Everything here
// needs WHATSAPP_SEND, checked in AmcOpportunityService, and is read-only.
//   GET  /config                       default survey link, AMC source name
//   GET  /amc-opportunities            AMC Opportunities (search + paging)
//   POST /amc-opportunities/lookup     the current state of chosen ones
//   GET  /followups                    the caller's follow-ups, every status (search, status, due dates, paging)
//   POST /followups/lookup             the current state of chosen follow-ups
// The follow-up endpoints need WHATSAPP_SEND and FOLLOWUP_VIEW and show only the
// narrower of the two scopes (FollowUpReminderService).
@RestController
@RequestMapping("/api/whatsapp-messages")
@RequiredArgsConstructor
public class WhatsAppMessagesController {

    private final AmcOpportunityService amcOpportunityService;
    private final FollowUpReminderService followUpReminderService;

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

    @GetMapping("/followups")
    public FollowUpReminderListResponse followUps(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String dueFrom,
            @RequestParam(required = false) String dueTo,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size) {
        return followUpReminderService.search(search, status, dueFrom, dueTo, page, size);
    }

    // POST so the ids travel in the body.
    @PostMapping("/followups/lookup")
    public FollowUpReminderListResponse lookupFollowUps(@RequestBody FollowUpReminderLookupRequest request) {
        return followUpReminderService.lookup(request.getIds());
    }
}
