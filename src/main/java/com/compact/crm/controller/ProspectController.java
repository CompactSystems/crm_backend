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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
    //
    // `columns`: comma-separated keys from the allowlist below, in the order
    // wanted. The Prospects page sends its visible column keys (the same keys
    // as ALL_COLUMNS in pages/Prospects.jsx), so the file holds exactly those
    // columns. Not sent (an older client) = the full default set. Sent but
    // empty, or naming a key that is not on the allowlist = 400; nothing is
    // ever read from the entity by a caller-supplied name.
    @RequestMapping(value = "/export", method = {RequestMethod.GET, RequestMethod.POST})
    public ResponseEntity<byte[]> export(
            @ModelAttribute ProspectSearchCriteria criteria,
            @RequestParam(required = false) String sortBy,
            @RequestParam(required = false) String sortDir,
            @RequestParam(required = false) String ids,
            @RequestParam(required = false) String excludeIds,
            @RequestParam(required = false) String columns,
            @RequestParam(required = false) String format) {

        // Checked first, so a bad request does no work.
        boolean csv = TableExport.isCsv(format);
        Map<String, TableExport.Column<Prospect>> catalog = exportCatalog(csv);
        List<TableExport.Column<Prospect>> chosen = chooseColumns(catalog, columns);

        List<Prospect> rows = prospectService.findForExport(
                criteria, parseIds(ids), parseIds(excludeIds), sortBy, sortDir);

        // Lazy associations (assignee, converted lead) are loaded by the export
        // query or read through ids, so no open transaction is needed here.
        return TableExport.response("prospects", format, "Prospects", chosen, rows);
    }

    // What the file holds when the request names no columns: the full set
    // this export has always had.
    static final List<String> DEFAULT_EXPORT_COLUMNS = List.of(
            "name", "jobTitle", "seniority", "department", "company", "email", "emailStatus",
            "secondaryEmail", "workPhone", "mobilePhone", "linkedin", "city", "state", "country",
            "companyWebsite", "companyLinkedin", "companyPhone", "companyAddress", "companyCity",
            "companyState", "companyCountry", "industry", "companyDescription", "fitNotes",
            "targetTitles", "outreachStatus", "converted", "assignedEmployee", "nextAction",
            "lastContacted", "provider", "sourceOwner", "createdAt");

    static List<TableExport.Column<Prospect>> chooseColumns(
            Map<String, TableExport.Column<Prospect>> catalog, String requested) {

        if (requested == null) {
            return DEFAULT_EXPORT_COLUMNS.stream().map(catalog::get).toList();
        }

        Set<String> keys = new LinkedHashSet<>();

        for (String key : requested.split(",")) {

            String k = key.trim();

            if (k.isEmpty()) {
                continue;
            }

            if (!catalog.containsKey(k)) {
                throw new IllegalArgumentException("Unknown export column: " + k);
            }

            keys.add(k);
        }

        if (keys.isEmpty()) {
            throw new IllegalArgumentException("Select at least one column to export.");
        }

        return keys.stream().map(catalog::get).toList();
    }

    // Every column a Prospect export can contain. The first group is keyed like
    // the Prospects table's columns; the rest only exist in the default file.
    static Map<String, TableExport.Column<Prospect>> exportCatalog(boolean csv) {

        Map<String, TableExport.Column<Prospect>> c = new LinkedHashMap<>();

        // ---- the Prospects table's columns ----
        c.put("name", text(csv, "Name", Prospect::getFullName));
        c.put("jobTitle", text(csv, "Job Title", Prospect::getJobTitle));
        c.put("company", text(csv, "Company", Prospect::getCompanyName));
        c.put("email", text(csv, "Email", Prospect::getEmail));
        // Same value as the table's Phone column: direct phone, else mobile.
        c.put("phone", text(csv, "Phone",
                p -> p.getWorkPhone() != null ? p.getWorkPhone() : p.getMobilePhone()));
        c.put("linkedin", text(csv, "LinkedIn", Prospect::getLinkedinUrl));
        c.put("status", text(csv, "Status", p -> p.getOutreachStatus().name()));
        c.put("assignedEmployee", text(csv, "Assigned Employee",
                p -> p.getAssignedEmployee() == null ? null : p.getAssignedEmployee().getName()));
        c.put("lastContacted", TableExport.Column.dateTime("Last Contacted", Prospect::getLastContactedAt));
        c.put("nextAction", text(csv, "Next Action", Prospect::getNextAction));
        c.put("provider", text(csv, "Source", Prospect::getProvider));
        c.put("seniority", text(csv, "Seniority", Prospect::getSeniority));
        c.put("department", text(csv, "Department", Prospect::getDepartment));
        c.put("industry", text(csv, "Industry", Prospect::getIndustry));
        c.put("city", text(csv, "City", Prospect::getCity));
        c.put("state", text(csv, "State", Prospect::getState));
        c.put("country", text(csv, "Country", Prospect::getCountry));
        c.put("createdAt", TableExport.Column.dateTime("Imported Date", Prospect::getCreatedAt));

        // ---- fields only the default file carries ----
        c.put("emailStatus", text(csv, "Email Status", Prospect::getEmailStatus));
        c.put("secondaryEmail", text(csv, "Secondary Email", Prospect::getSecondaryEmail));
        c.put("workPhone", text(csv, "Direct Phone", Prospect::getWorkPhone));
        c.put("mobilePhone", text(csv, "Mobile Phone", Prospect::getMobilePhone));
        c.put("companyWebsite", text(csv, "Company Website", Prospect::getCompanyWebsite));
        c.put("companyLinkedin", text(csv, "Company LinkedIn", Prospect::getCompanyLinkedinUrl));
        c.put("companyPhone", text(csv, "Company Phone", Prospect::getCompanyPhone));
        c.put("companyAddress", text(csv, "Company Address", Prospect::getCompanyAddress));
        c.put("companyCity", text(csv, "Company City", Prospect::getCompanyCity));
        c.put("companyState", text(csv, "Company State", Prospect::getCompanyState));
        c.put("companyCountry", text(csv, "Company Country", Prospect::getCompanyCountry));
        c.put("companyDescription", text(csv, "Company Description", Prospect::getCompanyDescription));
        c.put("fitNotes", text(csv, "Enrichment Notes", Prospect::getFitNotes));
        c.put("targetTitles", text(csv, "Target Titles", Prospect::getTargetTitles));
        c.put("outreachStatus", text(csv, "Outreach Status", p -> p.getOutreachStatus().name()));
        c.put("converted", text(csv, "Converted", p -> p.isConverted() ? "Yes" : "No"));
        c.put("sourceOwner", text(csv, "Source Owner", Prospect::getSourceOwner));

        return c;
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
