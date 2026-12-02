package com.compact.crm.controller;

import com.compact.crm.dto.request.LeadRequest;
import com.compact.crm.dto.request.ProspectActivityRequest;
import com.compact.crm.dto.request.ProspectBulkAssignRequest;
import com.compact.crm.dto.request.ProspectImportRequest;
import com.compact.crm.dto.request.ProspectUpdateRequest;
import com.compact.crm.dto.response.BulkOperationResult;
import com.compact.crm.dto.response.PageResponse;
import com.compact.crm.dto.response.ProspectConversionViews;
import com.compact.crm.dto.response.ProspectImportViews;
import com.compact.crm.dto.response.ProspectViews;
import com.compact.crm.dto.search.ProspectSearchCriteria;
import com.compact.crm.entity.Prospect;
import com.compact.crm.service.prospect.ProspectConversionService;
import com.compact.crm.service.prospect.ProspectImportService;
import com.compact.crm.service.prospect.ProspectService;
import com.compact.crm.util.TableExport;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.propertyeditors.CustomCollectionEditor;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;

import java.util.Arrays;
import java.util.List;
import java.util.function.Function;

// Prospects / Enrichment. ADMIN and EMPLOYEE only - every endpoint. The same rule is also
// applied to /api/prospects/** in config.SecurityConfig, which refuses other
// roles before a request body is even read.
@RestController
@RequestMapping("/api/prospects")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('ADMIN','EMPLOYEE')")
public class ProspectController {

    private final ProspectService prospectService;
    private final ProspectImportService importService;
    private final ProspectConversionService conversionService;

    // These filters hold free text from imported files ("Acme Data, Inc").
    // Spring would split a single value at its commas; each parameter value is
    // taken whole instead. Several values are sent as repeated parameters.
    @InitBinder
    void keepCommasInTextFilters(WebDataBinder binder) {
        for (String filter : List.of("provider", "emailStatus", "seniority")) {
            binder.registerCustomEditor(List.class, filter, new CustomCollectionEditor(List.class));
        }
    }

    @GetMapping
    public Page<ProspectViews.Row> list(
            @ModelAttribute ProspectSearchCriteria criteria,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            @RequestParam(required = false) String sortBy,
            @RequestParam(required = false) String sortDir) {
        return prospectService.search(criteria, page, size, sortBy, sortDir);
    }

    @GetMapping("/summary")
    public ProspectViews.Summary summary() {
        return prospectService.summary();
    }

    @GetMapping("/filter-options")
    public ProspectViews.FilterOptions filterOptions() {
        return prospectService.filterOptions();
    }

    @GetMapping("/{id:\\d+}")
    public ProspectViews.Detail detail(@PathVariable Long id) {
        return prospectService.detail(id);
    }

    @PutMapping("/{id:\\d+}")
    public ProspectViews.Detail update(@PathVariable Long id, @Valid @RequestBody ProspectUpdateRequest request) {
        return prospectService.update(id, request);
    }

    @PostMapping("/{id:\\d+}/activities")
    public ProspectViews.Detail addActivity(
            @PathVariable Long id, @Valid @RequestBody ProspectActivityRequest request) {
        return prospectService.addActivity(id, request);
    }

    @PostMapping("/bulk-assign")
    public BulkOperationResult bulkAssign(@Valid @RequestBody ProspectBulkAssignRequest request) {
        return prospectService.bulkAssign(request.getIds(), request.getAssignedEmployeeId());
    }

    // ---- convert to lead ------------------------------------------------------

    // Prefill values for the Lead form. Creates nothing.
    @GetMapping("/{id:\\d+}/conversion-draft")
    public ProspectConversionViews.Draft conversionDraft(@PathVariable Long id) {
        return conversionService.draft(id);
    }

    // The completed Lead form: the same request and validation as POST /api/leads.
    @PostMapping("/{id:\\d+}/convert")
    public ProspectConversionViews.Result convert(@PathVariable Long id, @Valid @RequestBody LeadRequest request) {
        return conversionService.convert(id, request);
    }

    // ---- import ---------------------------------------------------------------

    @PostMapping("/import/analyze")
    public ProspectImportViews.Analysis analyze(@RequestBody ProspectImportRequest request) {
        return importService.analyze(request);
    }

    @PostMapping("/import/preview")
    public ProspectImportViews.Preview preview(@RequestBody ProspectImportRequest request) {
        return importService.preview(request);
    }

    @PostMapping("/import/confirm")
    public ProspectImportViews.BatchDetail confirm(@RequestBody ProspectImportRequest request) {
        return importService.confirm(request);
    }

    @GetMapping("/import-batches")
    public PageResponse<ProspectImportViews.BatchSummary> batches(
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        return importService.batches(page, size);
    }

    @GetMapping("/import-batches/{id}")
    public ProspectImportViews.BatchDetail batch(@PathVariable Long id) {
        return importService.batch(id);
    }

    // ---- export ---------------------------------------------------------------

    // The same filtered, sorted set as the list; XLSX unless format=csv. GET,
    // or POST with ids / excludeIds as a form body for a large selection.
    @RequestMapping(value = "/export", method = {RequestMethod.GET, RequestMethod.POST})
    public ResponseEntity<byte[]> export(
            @ModelAttribute ProspectSearchCriteria criteria,
            @RequestParam(required = false) String sortBy,
            @RequestParam(required = false) String sortDir,
            @RequestParam(required = false) String ids,
            @RequestParam(required = false) String excludeIds,
            @RequestParam(required = false) String format) {

        List<Prospect> rows = prospectService.findForExport(
                criteria, parseIds(ids), parseIds(excludeIds), sortBy, sortDir);

        // Lazy associations (assignee, converted lead) are loaded by the export
        // query or read through ids, so no open transaction is needed here.
        boolean csv = TableExport.isCsv(format);

        List<TableExport.Column<Prospect>> columns = List.of(
                text(csv, "Name", Prospect::getFullName),
                text(csv, "Job Title", Prospect::getJobTitle),
                text(csv, "Seniority", Prospect::getSeniority),
                text(csv, "Department", Prospect::getDepartment),
                text(csv, "Company", Prospect::getCompanyName),
                text(csv, "Email", Prospect::getEmail),
                text(csv, "Email Status", Prospect::getEmailStatus),
                text(csv, "Secondary Email", Prospect::getSecondaryEmail),
                text(csv, "Direct Phone", Prospect::getWorkPhone),
                text(csv, "Mobile Phone", Prospect::getMobilePhone),
                text(csv, "LinkedIn", Prospect::getLinkedinUrl),
                text(csv, "City", Prospect::getCity),
                text(csv, "State", Prospect::getState),
                text(csv, "Country", Prospect::getCountry),
                text(csv, "Company Website", Prospect::getCompanyWebsite),
                text(csv, "Company LinkedIn", Prospect::getCompanyLinkedinUrl),
                text(csv, "Company Phone", Prospect::getCompanyPhone),
                text(csv, "Company Address", Prospect::getCompanyAddress),
                text(csv, "Company City", Prospect::getCompanyCity),
                text(csv, "Company State", Prospect::getCompanyState),
                text(csv, "Company Country", Prospect::getCompanyCountry),
                text(csv, "Industry", Prospect::getIndustry),
                text(csv, "Company Description", Prospect::getCompanyDescription),
                text(csv, "Enrichment Notes", Prospect::getFitNotes),
                text(csv, "Target Titles", Prospect::getTargetTitles),
                text(csv, "Outreach Status", p -> p.getOutreachStatus().name()),
                text(csv, "Converted", p -> p.isConverted() ? "Yes" : "No"),
                text(csv, "Assigned Employee",
                        p -> p.getAssignedEmployee() == null ? null : p.getAssignedEmployee().getName()),
                text(csv, "Next Action", Prospect::getNextAction),
                TableExport.Column.dateTime("Last Contacted", Prospect::getLastContactedAt),
                text(csv, "Source", Prospect::getProvider),
                text(csv, "Source Owner", Prospect::getSourceOwner),
                TableExport.Column.dateTime("Imported Date", Prospect::getCreatedAt));

        return TableExport.response("prospects", format, "Prospects", columns, rows);
    }

    // Imported text comes from third parties. In a CSV, a value that a
    // spreadsheet would run as a formula gets a leading apostrophe (XLSX text
    // cells are never evaluated). Phone numbers such as +91 98... are kept.
    private static TableExport.Column<Prospect> text(boolean csv, String header, Function<Prospect, String> value) {
        return TableExport.Column.text(header, csv ? p -> csvSafe(value.apply(p)) : value);
    }

    static String csvSafe(String v) {
        if (v == null || v.isEmpty()) {
            return v;
        }
        char first = v.charAt(0);
        boolean formula = first == '=' || first == '@' || first == '\t' || first == '\r'
                || ((first == '+' || first == '-') && !v.matches("[+-][\\d\\s().-]*"));
        return formula ? "'" + v : v;
    }

    private static List<Long> parseIds(String ids) {
        if (ids == null || ids.isBlank()) {
            return null;
        }
        return Arrays.stream(ids.split(",")).map(String::trim).filter(s -> !s.isEmpty()).map(Long::valueOf).toList();
    }
}
