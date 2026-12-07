package com.compact.crm.controller;

import com.compact.crm.dto.request.BulkIdsRequest;
import com.compact.crm.dto.request.OpportunityRequest;
import com.compact.crm.dto.request.ReturnToInProgressRequest;
import com.compact.crm.dto.response.BulkOperationResult;
import com.compact.crm.dto.response.DeleteImpactResponse;
import com.compact.crm.dto.response.WorkflowAlertsResponse;
import com.compact.crm.dto.search.OpportunitySearchCriteria;
import com.compact.crm.entity.Lead;
import com.compact.crm.entity.Opportunity;
import com.compact.crm.enums.SalesStageType;
import com.compact.crm.service.OpportunityService;
import com.compact.crm.util.TableExport;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/opportunities")
@RequiredArgsConstructor
public class OpportunityController {

    private final OpportunityService opportunityService;

    @PostMapping("/convert/{leadId}")
    public Opportunity convertLeadToOpportunity(
            @PathVariable Long leadId,
            @RequestBody OpportunityRequest request) {

        return opportunityService.convertLeadToOpportunity(leadId, request);
    }

    @GetMapping
    public Page<Opportunity> getAllOpportunities(
            @ModelAttribute OpportunitySearchCriteria criteria,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            @RequestParam(required = false) String sortBy,
            @RequestParam(required = false) String sortDir
    ) {
        return opportunityService.searchOpportunities(criteria, page, size, sortBy, sortDir);
    }

    @GetMapping("/in-progress")
    public Page<Opportunity> getInProgressOpportunities(
            @ModelAttribute OpportunitySearchCriteria criteria,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            @RequestParam(required = false) String sortBy,
            @RequestParam(required = false) String sortDir
    ) {
        return opportunityService.searchInProgressOpportunities(criteria, page, size, sortBy, sortDir);
    }

    @GetMapping("/postponed")
    public Page<Opportunity> getPostponedOpportunities(
            @ModelAttribute OpportunitySearchCriteria criteria,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            @RequestParam(required = false) String sortBy,
            @RequestParam(required = false) String sortDir
    ) {
        criteria.setStageType(SalesStageType.POSTPONED);
        return opportunityService.searchOpportunities(criteria, page, size, sortBy, sortDir);
    }

    @GetMapping("/dropped")
    public Page<Opportunity> getDroppedOpportunities(
            @ModelAttribute OpportunitySearchCriteria criteria,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            @RequestParam(required = false) String sortBy,
            @RequestParam(required = false) String sortDir
    ) {
        criteria.setStageType(SalesStageType.LEGACY_DROPPED);
        return opportunityService.searchOpportunities(criteria, page, size, sortBy, sortDir);
    }

    @GetMapping("/lost")
    public Page<Opportunity> getLostOpportunities(
            @ModelAttribute OpportunitySearchCriteria criteria,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            @RequestParam(required = false) String sortBy,
            @RequestParam(required = false) String sortDir
    ) {
        criteria.setStageType(SalesStageType.LOST);
        return opportunityService.searchOpportunities(criteria, page, size, sortBy, sortDir);
    }

    @GetMapping("/unresponsive")
    public Page<Opportunity> getUnresponsiveOpportunities(
            @ModelAttribute OpportunitySearchCriteria criteria,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            @RequestParam(required = false) String sortBy,
            @RequestParam(required = false) String sortDir
    ) {
        // Unresponsive was retired into DROPPED: still-unresponsive ones plus
        // those moved to Dropped (provenance) and still there.
        criteria.setFormerStageType(SalesStageType.LEGACY_UNRESPONSIVE);
        return opportunityService.searchOpportunities(criteria, page, size, sortBy, sortDir);
    }

    @GetMapping("/invalid")
    public Page<Opportunity> getInvalidOpportunities(
            @ModelAttribute OpportunitySearchCriteria criteria,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            @RequestParam(required = false) String sortBy,
            @RequestParam(required = false) String sortDir
    ) {
        // Invalid was retired into LOST: still-invalid ones plus those moved to
        // Lost (provenance) and still there.
        criteria.setFormerStageType(SalesStageType.LEGACY_INVALID);
        return opportunityService.searchOpportunities(criteria, page, size, sortBy, sortDir);
    }

    // Non-blocking Dashboard reminders (expired closing dates, no upcoming
    // follow-up, postponed review dates due). Read-only.
    @GetMapping("/workflow-alerts")
    public WorkflowAlertsResponse getWorkflowAlerts() {
        return opportunityService.getWorkflowAlerts();
    }

    // "OK" on a postponed review-date reminder - does NOT change the stage.
    @PostMapping("/{id}/postponed-reminder/acknowledge")
    public Opportunity acknowledgePostponedReminder(@PathVariable Long id) {
        return opportunityService.acknowledgePostponedReminder(id);
    }

    // Explicit, separate action: POSTPONED -> IN PROGRESS.
    @PostMapping("/{id}/return-to-in-progress")
    public Opportunity returnToInProgress(
            @PathVariable Long id,
            @RequestBody(required = false) ReturnToInProgressRequest request) {

        return opportunityService.returnToInProgress(id, request);
    }

    @GetMapping("/{id}")
    public Opportunity getOpportunityById(@PathVariable Long id) {
        return opportunityService.getOpportunityById(id);
    }

    // Role/scope checks live in the service (OPPORTUNITY_MANAGE); changing the
    // organisation name is additionally ADMIN only, enforced there.
    @PutMapping("/{id}")
    public Opportunity updateOpportunity(
            @PathVariable Long id,
            @RequestBody OpportunityRequest request) {

        return opportunityService.updateOpportunity(id, request);
    }

    // ADMIN only (401 without a token, 403 otherwise; re-checked in the service).
    @PutMapping("/{id}/assigned-employee")
    @PreAuthorize("hasRole('ADMIN')")
    public Opportunity reassignOpportunity(
            @PathVariable Long id,
            @jakarta.validation.Valid @RequestBody com.compact.crm.dto.request.AssignEmployeeRequest request) {

        return opportunityService.reassignOpportunity(id, request.getEmployeeId());
    }

    @DeleteMapping("/{id}")
    public void deleteOpportunity(@PathVariable Long id) {
        opportunityService.deleteOpportunity(id);
    }

    // Preview for the delete confirmation dialog - what deleting this
    // Opportunity will also remove (a Won Customer conversion, and its
    // FollowUps), before the Admin commits to it. Same OPPORTUNITY_DELETE
    // authorization as the delete itself.
    @GetMapping("/{id}/delete-impact")
    public DeleteImpactResponse getOpportunityDeleteImpact(@PathVariable Long id) {
        return opportunityService.getDeleteImpact(id);
    }

    @PostMapping("/bulk-delete")
    public BulkOperationResult bulkDeleteOpportunities(@Valid @RequestBody BulkIdsRequest request) {
        return opportunityService.bulkDeleteOpportunities(request.getIds());
    }

    // Every column an Opportunity export can contain, keyed by the same keys
    // as the Opportunities list's column chooser (pages/Opportunities.jsx).
    // Contact details, products and batteries are the Opportunity's OWN
    // current values (editable after conversion), not the original Lead's.
    private static final Map<String, TableExport.Column<Opportunity>> EXPORT_COLUMNS = exportColumns();

    // Used when the request names no (known) columns - an older client.
    private static final List<String> DEFAULT_EXPORT_COLUMNS = List.of(
            "company", "contactPerson", "contactPhone", "contactEmail", "title", "products", "batteries",
            "value", "date", "stage", "subStatus", "assignedEmployee", "createdAt");

    private static Map<String, TableExport.Column<Opportunity>> exportColumns() {

        Map<String, TableExport.Column<Opportunity>> c = new LinkedHashMap<>();

        c.put("company", TableExport.Column.text("Company", o -> lead(o) != null ? lead(o).getCompanyName() : null));
        c.put("title", TableExport.Column.text("Opportunity Title", Opportunity::getTitle));
        c.put("contactPerson", TableExport.Column.text("Contact Person", Opportunity::getContactPerson));
        c.put("contactPhone", TableExport.Column.text("Contact Phone", Opportunity::getContactPhone));
        c.put("contactEmail", TableExport.Column.text("Contact Email", Opportunity::getContactEmail));
        c.put("products", TableExport.Column.text("Products", OpportunityService::describeProducts));
        c.put("batteries", TableExport.Column.text("Batteries", OpportunityService::describeBatteries));
        c.put("amcFromDate", TableExport.Column.date("AMC From Date",
                o -> lead(o) != null ? lead(o).getAmcFromDate() : null));
        c.put("amcToDate", TableExport.Column.date("AMC To Date",
                o -> lead(o) != null ? lead(o).getAmcToDate() : null));
        c.put("value", TableExport.Column.decimal("Value", Opportunity::getProductValue));
        c.put("date", TableExport.Column.date("Expected Closing Date", Opportunity::getExpectedClosingDate));
        c.put("stage", TableExport.Column.text("Stage", o -> o.getSalesStage() != null ? o.getSalesStage().getName() : null));
        c.put("subStatus", TableExport.Column.text("Sub-Status",
                o -> o.getEffectiveSubStatus() != null ? o.getEffectiveSubStatus().name() : null));
        c.put("assignedEmployee", TableExport.Column.text("Assigned Employee",
                o -> lead(o) != null && lead(o).getAssignedEmployee() != null ? lead(o).getAssignedEmployee().getName() : null));
        c.put("industry", TableExport.Column.text("Industry",
                o -> lead(o) != null && lead(o).getIndustry() != null ? lead(o).getIndustry().getName() : null));
        c.put("city", TableExport.Column.text("City", o -> lead(o) != null ? lead(o).getCity() : null));
        c.put("state", TableExport.Column.text("State", o -> lead(o) != null ? lead(o).getState() : null));
        c.put("leadSource", TableExport.Column.text("Lead Source",
                o -> lead(o) != null && lead(o).getLeadSource() != null ? lead(o).getLeadSource().getName() : null));
        c.put("leadValidity", TableExport.Column.text("Validity",
                o -> o.getLeadValidity() != null ? o.getLeadValidity().name() : null));
        c.put("nextFollowUp", TableExport.Column.dateTime("Next Follow-up", Opportunity::getNextFollowUpDate));
        c.put("postponedReviewDate", TableExport.Column.date("Postponed Review Date", Opportunity::getPostponedReviewDate));
        c.put("postponedReason", TableExport.Column.text("Postponed Reason", Opportunity::getPostponedReason));
        c.put("lostReason", TableExport.Column.text("Lost Reason", Opportunity::getLostReason));
        c.put("previouslyNew", TableExport.Column.text("Previously New", o -> o.isPreviouslyNew() ? "Yes" : null));
        c.put("retiredStageName", TableExport.Column.text("Previous Stage (retired)", Opportunity::getRetiredStageName));
        c.put("createdAt", TableExport.Column.dateTime("Created Date", Opportunity::getCreatedAt));
        c.put("updatedAt", TableExport.Column.dateTime("Last Modified", Opportunity::getUpdatedAt));

        return c;
    }

    private static Lead lead(Opportunity o) {
        return o.getLead();
    }

    // XLSX by default (`format=csv` for CSV). Same RBAC scope + filters as the
    // list; the caller needs OPPORTUNITY_EXPORT and never gets more than their
    // OPPORTUNITY_VIEW scope (see OpportunityService.findForExport).
    //  - `columns`: comma-separated column keys (see EXPORT_COLUMNS), in order.
    //  - `ids`: export exactly these rows (still scoped and filtered).
    //  - `excludeIds`: with no `ids`, every matching row except these - the
    //    "select all N matching records" selection minus unticked rows.
    // GET, or POST with the same parameters as a form body - used for a
    // large selection whose `ids` would not fit in a URL. Same scope,
    // permission and filters either way.
    @RequestMapping(value = "/export", method = {RequestMethod.GET, RequestMethod.POST})
    public ResponseEntity<byte[]> exportOpportunities(
            @ModelAttribute OpportunitySearchCriteria criteria,
            @RequestParam(required = false) String sortBy,
            @RequestParam(required = false) String sortDir,
            @RequestParam(required = false) String ids,
            @RequestParam(required = false) String excludeIds,
            @RequestParam(required = false) String columns,
            @RequestParam(required = false) String format
    ) {

        List<Opportunity> opportunities = opportunityService.findForExport(
                criteria, parseIds(ids), parseIds(excludeIds), sortBy, sortDir);

        List<TableExport.Column<Opportunity>> exportColumns =
                TableExport.select(EXPORT_COLUMNS, columns, DEFAULT_EXPORT_COLUMNS);

        // The In Progress tab exports with activeOnly=true: A-Z by organisation
        // name over the whole exported dataset, with a leading S. No. column.
        // Every other export keeps its own order and columns.
        if (Boolean.TRUE.equals(criteria.getActiveOnly())) {
            opportunities = sortByOrganisation(opportunities);
            exportColumns = withSerialNumber(exportColumns, opportunities);
        }

        return TableExport.response("opportunities", format, "Opportunities", exportColumns, opportunities);
    }

    // Case-insensitive A-Z by the Lead's company name; blank/missing names last;
    // Opportunity id breaks ties so the order is stable.
    static List<Opportunity> sortByOrganisation(List<Opportunity> rows) {

        java.util.Comparator<Opportunity> byName = java.util.Comparator.comparing(
                o -> lead(o) == null || lead(o).getCompanyName() == null ? "" : lead(o).getCompanyName().trim(),
                String.CASE_INSENSITIVE_ORDER);

        return rows.stream()
                .sorted(java.util.Comparator
                        .comparing((Opportunity o) -> lead(o) == null || lead(o).getCompanyName() == null
                                || lead(o).getCompanyName().isBlank())
                        .thenComparing(byName)
                        .thenComparing(Opportunity::getId, java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder())))
                .toList();
    }

    // "S. No." as the first column: 1..N in the order of the (sorted) rows.
    static List<TableExport.Column<Opportunity>> withSerialNumber(
            List<TableExport.Column<Opportunity>> columns, List<Opportunity> sortedRows) {

        Map<Opportunity, Integer> position = new java.util.IdentityHashMap<>();

        for (int i = 0; i < sortedRows.size(); i++) {
            position.put(sortedRows.get(i), i + 1);
        }

        List<TableExport.Column<Opportunity>> withIndex = new java.util.ArrayList<>();
        withIndex.add(TableExport.Column.integer("S. No.", position::get));
        withIndex.addAll(columns);

        return withIndex;
    }

    // "Backup Opportunities": ONE workbook (sheet "Opportunities") holding every
    // opportunity the caller is authorized to see, with every exportable field.
    // Deliberately takes no filters, paging, selection or column parameters -
    // none of the list's UI state can narrow it. The RBAC scope and the
    // OPPORTUNITY_EXPORT permission are still enforced by
    // OpportunityService.findForExport. Read-only apart from the usual export
    // audit-log entry. ADMIN only: enforced here (401 without a token, 403 for
    // MANAGER / EMPLOYEE) on top of the permission checks above - the
    // frontend hiding the menu item is only a convenience.
    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/backup")
    public ResponseEntity<byte[]> backupOpportunities() {

        List<Opportunity> opportunities = opportunityService.findForExport(
                new OpportunitySearchCriteria(), null, null, null, null);

        return TableExport.response("Backup Opportunities", "xlsx", "Opportunities",
                backupColumns(), opportunities);
    }

    // Stable column order: reference id first, then every column of the
    // export catalog (the same fields as the list's column chooser), then
    // the retirement timestamp.
    static List<TableExport.Column<Opportunity>> backupColumns() {

        List<TableExport.Column<Opportunity>> columns = new java.util.ArrayList<>();

        columns.add(TableExport.Column.integer("Opportunity ID", Opportunity::getId));
        columns.addAll(EXPORT_COLUMNS.values());
        columns.add(TableExport.Column.dateTime("Retired Stage Moved On", Opportunity::getRetiredStageMovedAt));

        return columns;
    }

    private List<Long> parseIds(String ids) {

        if (ids == null || ids.isBlank()) {
            return null;
        }

        return Arrays.stream(ids.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(Long::valueOf)
                .toList();
    }
}
