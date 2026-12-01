package com.compact.crm.dto.response;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

// Responses of the prospect endpoints (ADMIN only). Entities are never
// serialized directly.
public final class ProspectViews {

    private ProspectViews() {
    }

    public record Row(Long id, String fullName, String jobTitle, String companyName, String email,
                      String emailStatus, String phone, String linkedinUrl, String outreachStatus,
                      boolean converted, Long convertedLeadId, Long assignedEmployeeId,
                      String assignedEmployeeName, LocalDateTime lastContactedAt, String nextAction,
                      String seniority, String department, String city, String state, String country,
                      String industry, String provider, LocalDateTime createdAt) {
    }

    public record Activity(Long id, String type, String channel, String details, LocalDateTime occurredAt,
                           String employeeName) {
    }

    public record Provenance(String provider, Long importBatchId, String fileName, LocalDateTime importedAt,
                             String importedByName, String sourceOwner, Map<String, String> otherSourceColumns) {
    }

    // leadId is null when the resulting Lead has since been deleted
    public record Conversion(LocalDateTime convertedAt, String convertedByName, Long leadId, String leadCompany) {
    }

    // fields: field key -> value, keys as in service.prospect.ProspectField
    public record Detail(Row summary, long version, Map<String, String> fields, LocalDateTime updatedAt,
                         Provenance provenance, Conversion conversion, List<Activity> activities,
                         List<ProspectImportViews.MatchView> relatedRecords) {
    }

    public record BatchOption(Long id, String fileName, LocalDateTime createdAt) {
    }

    public record FilterOptions(List<String> providers, List<String> emailStatuses, List<String> seniorities,
                                List<BatchOption> importBatches) {
    }

    // The status counts cover prospects that are NOT converted, so they and
    // `converted` add up to `total`. conversionRate is a percentage.
    public record Summary(long total, long uncontacted, long contacted, long interested, long notInterested,
                          long unresponsive, long converted, double conversionRate) {
    }
}
