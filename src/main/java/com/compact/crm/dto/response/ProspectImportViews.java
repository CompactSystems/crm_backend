package com.compact.crm.dto.response;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

// Responses of the prospect import and import history endpoints (ADMIN only).
public final class ProspectImportViews {

    private ProspectImportViews() {
    }

    public record Field(String key, String label, boolean companyLevel) {
    }

    public record SheetInfo(String name, List<String> headers, int rowCount, List<List<String>> sampleRows,
                            Map<String, Integer> suggestedMapping, Map<String, Integer> suggestedCompanyMapping) {
    }

    public record PreviousImport(Long id, String fileName, LocalDateTime createdAt, String importedByName,
                                 int createdCount) {
    }

    public record Analysis(String fileSha256, List<SheetInfo> sheets, String suggestedSheet,
                           String suggestedCompanySheet, String suggestedProvider, List<Field> fields,
                           List<PreviousImport> previousImports, int maxBytes, int maxRows, int maxColumns) {
    }

    // source: FILE_ROW (id = row number), PROSPECT, LEAD, CUSTOMER or OPPORTUNITY
    public record MatchView(String source, long id, String level, String reason, String name, String company,
                            String email, String jobTitle) {
    }

    // classification: NEW, POSSIBLE_MATCH, CONFIRMED_DUPLICATE or INVALID
    public record PreviewRow(int rowNumber, String classification, String name, String jobTitle, String company,
                             String email, String phone, String linkedinUrl, boolean companyJoined,
                             List<String> errors, List<String> warnings, List<MatchView> matches) {
    }

    public record PreviewCounts(int rowsRead, int newRows, int possibleMatches, int confirmedDuplicates,
                                int invalid) {
    }

    public record CompanyJoin(int matched, int unmatched, int ambiguous) {
    }

    public record Preview(String fileSha256, String reviewToken, String submissionId, PreviewCounts counts,
                          CompanyJoin companyJoin, List<PreviewRow> rows, List<PreviousImport> previousImports) {
    }

    // outcome: DUPLICATE, NEEDS_REVIEW, INVALID or FAILED (created rows are not listed)
    public record ReportRow(int rowNumber, String outcome, String reason) {
    }

    public record BatchSummary(Long id, String fileName, String provider, String sheetName, String status,
                               String importedByName, LocalDateTime createdAt, LocalDateTime completedAt,
                               int rowsRead, int createdCount, int duplicateCount, int reviewSkippedCount,
                               int invalidCount, int failedCount) {
    }

    public record BatchDetail(BatchSummary batch, long recordsPresent, List<ReportRow> rows) {
    }
}
