package com.compact.crm.service.prospect;

import com.compact.crm.dto.request.LeadRequest;
import com.compact.crm.dto.response.ProspectConversionViews.Draft;
import com.compact.crm.dto.response.ProspectConversionViews.LeadDraft;
import com.compact.crm.dto.response.ProspectConversionViews.Result;
import com.compact.crm.entity.Employee;
import com.compact.crm.entity.Industry;
import com.compact.crm.entity.Lead;
import com.compact.crm.entity.LeadSourceMaster;
import com.compact.crm.entity.Prospect;
import com.compact.crm.enums.LeadStatus;
import com.compact.crm.enums.ProspectActivityType;
import com.compact.crm.exception.ResourceNotFoundException;
import com.compact.crm.repository.IndustryRepository;
import com.compact.crm.repository.LeadSourceMasterRepository;
import com.compact.crm.repository.ProspectRepository;
import com.compact.crm.security.CurrentUserService;
import com.compact.crm.service.LeadService;
import com.compact.crm.util.BusinessClock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

// Convert to Lead, in two separate steps:
//  1. draft(): the values to prefill the ordinary Lead form with. Writes nothing.
//  2. convert(): the completed form. The Lead is created by the ordinary
//     LeadService.createLead - same validation, same assignment rules - inside
//     ONE transaction with the prospect update, holding a lock on the prospect
//     row, so a prospect can become at most one Lead and a failure leaves
//     neither half behind.
@Service
@RequiredArgsConstructor
public class ProspectConversionService {

    private final ProspectRepository prospectRepository;
    private final IndustryRepository industryRepository;
    private final LeadSourceMasterRepository leadSourceMasterRepository;
    private final CurrentUserService currentUserService;
    private final LeadService leadService;
    private final ProspectService prospectService;

    @Transactional(readOnly = true)
    public Draft draft(Long prospectId) {

        Prospect p = prospectRepository.findById(prospectId)
                .orElseThrow(() -> new ResourceNotFoundException("Prospect not found"));

        if (p.isConverted()) {
            return new Draft(p.getId(), p.getFullName(), true,
                    p.getConvertedLead() == null ? null : p.getConvertedLead().getId(), null, List.of());
        }

        List<String> notes = new ArrayList<>();

        // direct, then mobile - a company number is never used for the person
        String direct = personalLeadPhone(p.getWorkPhone(), p.getCompanyPhone());
        String mobile = personalLeadPhone(p.getMobilePhone(), p.getCompanyPhone());
        String phone = direct != null ? direct : mobile;
        String alternate = direct != null && mobile != null && !mobile.equals(direct) ? mobile : null;

        if (phone == null) {
            notes.add(p.getWorkPhone() == null && p.getMobilePhone() == null
                    ? "This prospect has no direct or mobile number. Enter the contact's 10-digit phone number."
                    : "The number(s) on file (" + onFile(p) + ") cannot be used as a 10-digit contact number. "
                            + "Enter the contact's 10-digit phone number.");
        }

        Industry industry = p.getIndustry() == null ? null
                : industryRepository.findByNameIgnoreCase(p.getIndustry().trim())
                        .filter(i -> !Boolean.FALSE.equals(i.getIsActive()))
                        .orElse(null);
        if (industry == null && p.getIndustry() != null) {
            notes.add("Industry on file: \"" + p.getIndustry() + "\". It is not in the Industry list; choose one.");
        }

        LeadSourceMaster source = p.getProvider() == null ? null
                : leadSourceMasterRepository.findByNameIgnoreCase(p.getProvider().trim())
                        .filter(s -> !Boolean.FALSE.equals(s.getIsActive()))
                        .orElse(null);
        if (source == null && p.getProvider() != null) {
            notes.add("Prospect source: \"" + p.getProvider() + "\". Choose the Lead Source.");
        }

        String pincode = p.getPostalCode() != null && p.getPostalCode().matches("\\d{6}") ? p.getPostalCode() : null;

        Employee assignee = p.getAssignedEmployee();
        if (assignee == null || Boolean.FALSE.equals(assignee.getIsActive())) {
            assignee = currentUserService.getCurrentEmployee();
        }

        LeadDraft draft = new LeadDraft(p.getCompanyName(), p.getFullName(), p.getJobTitle(), phone, alternate,
                p.getEmail(), p.getSecondaryEmail(), p.getCity(), p.getState(), pincode,
                industry == null ? null : industry.getId(), industry == null ? null : industry.getName(),
                source == null ? null : source.getId(), source == null ? null : source.getName(),
                LeadStatus.NEW.name(), assignee.getId(), description(p));

        return new Draft(p.getId(), p.getFullName(), false, null, draft, notes);
    }

    private static String personalLeadPhone(String value, String companyPhone) {
        return ProspectNormalizer.personalPhone(value, companyPhone) == null
                ? null : ProspectNormalizer.leadPhone(value);
    }

    private static String onFile(Prospect p) {
        return String.join(", ", java.util.stream.Stream.of(p.getWorkPhone(), p.getMobilePhone())
                .filter(Objects::nonNull).toList());
    }

    // Enrichment details that have no Lead field of their own, clearly labelled
    // and editable in the form. Empty parts are left out.
    private static String description(Prospect p) {

        StringBuilder text = new StringBuilder();

        line(text, "Why UPS fits", p.getFitNotes());
        line(text, "About the company", p.getCompanyDescription());
        line(text, "Company website", p.getCompanyWebsite());
        line(text, "LinkedIn (contact)", p.getLinkedinUrl());
        line(text, "LinkedIn (company)", p.getCompanyLinkedinUrl());
        line(text, "Company address", p.getCompanyAddress());

        return text.length() == 0 ? null
                : "From prospect enrichment" + (p.getProvider() == null ? "" : " (" + p.getProvider() + ")")
                        + ":\n" + text.toString().trim();
    }

    private static void line(StringBuilder text, String label, String value) {
        if (value != null) {
            text.append(label).append(": ").append(value).append('\n');
        }
    }

    @Transactional
    public Result convert(Long prospectId, LeadRequest request) {

        // Locked before it is read: a double click, a retry or a second session
        // waits here and then sees the first one's result.
        Prospect p = prospectRepository.findLockedById(prospectId)
                .orElseThrow(() -> new ResourceNotFoundException("Prospect not found"));

        if (p.isConverted()) {
            Lead existing = p.getConvertedLead();
            return new Result(true, existing == null ? null : existing.getId(),
                    existing == null ? null : existing.getCompanyName());
        }

        Lead lead = leadService.createLead(request);

        Employee admin = currentUserService.getCurrentEmployee();

        p.setConvertedLead(lead);
        p.setConvertedAt(BusinessClock.now());
        p.setConvertedBy(admin);

        prospectService.record(p, admin, ProspectActivityType.CONVERSION, null,
                "Converted to Lead #" + lead.getId(), BusinessClock.now());

        prospectRepository.saveAndFlush(p);

        return new Result(false, lead.getId(), lead.getCompanyName());
    }
}
