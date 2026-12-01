package com.compact.crm.dto.response;

import java.util.List;

public final class ProspectConversionViews {

    private ProspectConversionViews() {
    }

    // The Lead form's starting values. A null means the prospect has nothing
    // suitable: the administrator fills it in. Products are never prefilled.
    public record LeadDraft(String companyName, String contactPerson, String designation, String phone,
                            String alternatePhone, String email, String secondaryEmail, String city,
                            String state, String pincode, Long industryId, String industryName,
                            Long leadSourceId, String leadSourceName, String leadStatus,
                            Long assignedEmployeeId, String description) {
    }

    // draft is null when already converted. leadId is null for an unconverted
    // prospect, and for a converted one whose Lead has since been deleted.
    // notes: what the administrator should know while completing the form.
    public record Draft(Long prospectId, String prospectName, boolean alreadyConverted, Long leadId,
                        LeadDraft draft, List<String> notes) {
    }

    // alreadyConverted = true: nothing was created by this request.
    public record Result(boolean alreadyConverted, Long leadId, String leadCompany) {
    }
}
