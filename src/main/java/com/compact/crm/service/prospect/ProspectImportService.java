package com.compact.crm.service.prospect;

import com.compact.crm.dto.request.ProspectImportRequest;
import com.compact.crm.dto.response.PageResponse;
import com.compact.crm.dto.response.ProspectImportViews.*;
import com.compact.crm.entity.Employee;
import com.compact.crm.entity.Prospect;
import com.compact.crm.entity.ProspectImportBatch;
import com.compact.crm.enums.ProspectImportStatus;
import com.compact.crm.enums.ProspectStatus;
import com.compact.crm.exception.ProspectConflictException;
import com.compact.crm.exception.ResourceNotFoundException;
import com.compact.crm.repository.EmployeeRepository;
import com.compact.crm.repository.ProspectImportBatchRepository;
import com.compact.crm.repository.ProspectRepository;
import com.compact.crm.security.CurrentUserService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

// The prospect import: analyze -> preview -> confirm. ADMIN and EMPLOYEE only (enforced on
// the controller and in SecurityConfig). Analyze and preview write nothing.
//
// Confirm is deliberately NOT one transaction: each row is saved in its own, so
// one failed row cannot undo the others, and the batch report says exactly what
// happened to every row. While saving a row the import holds the identity lock
// stripes of that row and looks for it again, so two imports running at the same
// time cannot both create the same person.
@Slf4j
@Service
@RequiredArgsConstructor
public class ProspectImportService {

    private static final int SAMPLE_ROWS = 5;
    private static final int MAX_MATCHES_SHOWN = 5;
    private static final ObjectMapper JSON = new ObjectMapper();

    private final ProspectRepository prospectRepository;
    private final ProspectImportBatchRepository batchRepository;
    private final EmployeeRepository employeeRepository;
    private final CurrentUserService currentUserService;
    private final ProspectCandidateLoader candidateLoader;
    private final ProspectIdentityLocks identityLocks;
    private final PlatformTransactionManager transactionManager;
    private final EntityManager entityManager;

    private enum Classification {
        NEW, POSSIBLE_MATCH, CONFIRMED_DUPLICATE, INVALID
    }

    private record Assessed(ProspectRowParser.ParsedRow row, Classification classification,
                            List<ProspectMatcher.Match> matches) {
    }

    private record Prepared(String fileSha256, String reviewToken, String provider, String sheetName,
                            List<Assessed> rows, ProspectRowParser.CompanyJoin companyJoin) {
    }

    // ---- step 1: what is in the file -----------------------------------------

    public Analysis analyze(ProspectImportRequest request) {

        List<SpreadsheetReader.Sheet> sheets = SpreadsheetReader.read(request.getFileName(), request.getContent());
        String sha = sha256(request.getContent());

        List<SheetInfo> infos = sheets.stream()
                .map(s -> new SheetInfo(s.name(), s.headers(), s.rows().size(),
                        s.rows().stream().limit(SAMPLE_ROWS)
                                .map(r -> java.util.stream.IntStream.range(0, s.headers().size())
                                        .mapToObj(i -> r.cell(i) == null ? "" : r.cell(i)).toList())
                                .toList(),
                        ProspectField.suggest(s.headers(), false),
                        ProspectField.suggest(s.headers(), true)))
                .toList();

        // the contact sheet has person names; a company sheet has company data only
        SheetInfo contacts = infos.stream()
                .filter(s -> s.rowCount() > 0 && hasName(s.suggestedMapping()))
                .findFirst()
                .orElse(infos.get(0));

        String companySheet = infos.stream()
                .filter(s -> s != contacts && s.rowCount() > 0 && !hasName(s.suggestedMapping())
                        && s.suggestedCompanyMapping().containsKey(ProspectField.COMPANY_NAME.key())
                        && s.suggestedCompanyMapping().size() > 1)
                .map(SheetInfo::name)
                .findFirst()
                .orElse(null);

        List<Field> fields = java.util.Arrays.stream(ProspectField.values())
                .map(f -> new Field(f.key(), f.label(), f.companyLevel()))
                .toList();

        return new Analysis(sha, infos, contacts.name(), companySheet, suggestProvider(contacts.headers()), fields,
                previousImports(sha), SpreadsheetReader.MAX_BYTES, SpreadsheetReader.MAX_ROWS,
                SpreadsheetReader.MAX_COLUMNS);
    }

    private static boolean hasName(Map<String, Integer> mapping) {
        return mapping.containsKey(ProspectField.FIRST_NAME.key())
                || mapping.containsKey(ProspectField.LAST_NAME.key())
                || mapping.containsKey(ProspectField.FULL_NAME.key());
    }

    // Only a suggestion; the administrator picks or types the source name.
    private static String suggestProvider(List<String> headers) {
        List<String> lower = headers.stream().map(h -> h.toLowerCase(java.util.Locale.ROOT)).toList();
        if (lower.stream().anyMatch(h -> h.startsWith("prospeo "))) {
            return "Prospeo";
        }
        if (lower.contains("person linkedin url") && lower.contains("company name")) {
            return "Apollo";
        }
        return "Generic";
    }

    // ---- step 2: validate and find duplicates, writing nothing ----------------

    public Preview preview(ProspectImportRequest request) {

        TransactionTemplate readOnly = new TransactionTemplate(transactionManager);
        readOnly.setReadOnly(true);

        return readOnly.execute(status -> {

            Prepared prepared = prepare(request);

            List<PreviewRow> rows = prepared.rows().stream().map(ProspectImportService::toView).toList();

            ProspectRowParser.CompanyJoin join = prepared.companyJoin();

            return new Preview(prepared.fileSha256(), prepared.reviewToken(), UUID.randomUUID().toString(),
                    new PreviewCounts(rows.size(), count(prepared, Classification.NEW),
                            count(prepared, Classification.POSSIBLE_MATCH),
                            count(prepared, Classification.CONFIRMED_DUPLICATE),
                            count(prepared, Classification.INVALID)),
                    join == null ? null : new CompanyJoin(join.matched(), join.unmatched(), join.ambiguous()),
                    rows, previousImports(prepared.fileSha256()));
        });
    }

    private static int count(Prepared prepared, Classification c) {
        return (int) prepared.rows().stream().filter(r -> r.classification() == c).count();
    }

    private static PreviewRow toView(Assessed a) {

        Prospect p = a.row().prospect();

        List<MatchView> matches = a.matches().stream()
                .limit(MAX_MATCHES_SHOWN)
                .map(m -> new MatchView(m.with().source().name(), m.with().id(), m.level().name(), m.reason(),
                        m.with().name(), m.with().company(), m.with().email(), m.with().jobTitle()))
                .toList();

        return new PreviewRow(a.row().rowNumber(), a.classification().name(), p.getFullName(), p.getJobTitle(),
                p.getCompanyName(), p.getEmail(),
                p.getWorkPhone() != null ? p.getWorkPhone() : p.getMobilePhone(), p.getLinkedinUrl(),
                a.row().companyJoined(), a.row().errors(), a.row().warnings(), matches);
    }

    // Reads the file with the given mapping and classifies every row against the
    // CRM and the rows above it.
    private Prepared prepare(ProspectImportRequest request) {

        String provider = request.getProvider() == null || request.getProvider().isBlank()
                ? "Generic" : request.getProvider().trim();
        if (provider.length() > 100) {
            throw new IllegalArgumentException("The source name is longer than 100 characters.");
        }

        List<SpreadsheetReader.Sheet> sheets = SpreadsheetReader.read(request.getFileName(), request.getContent());
        SpreadsheetReader.Sheet contacts = sheet(sheets, request.getSheetName());

        SpreadsheetReader.Sheet companies = null;
        Map<ProspectField, Integer> companyMapping = Map.of();

        if (request.getCompanySheetName() != null && !request.getCompanySheetName().isBlank()) {
            companies = sheet(sheets, request.getCompanySheetName());
            if (companies == contacts) {
                throw new IllegalArgumentException("The company sheet must be a different sheet from the contacts.");
            }
            companyMapping = ProspectRowParser.resolveMapping(request.getCompanyMapping(), companies, true);
        }

        ProspectRowParser.Result parsed = ProspectRowParser.parse(contacts,
                ProspectRowParser.resolveMapping(request.getMapping(), contacts, false),
                companies, companyMapping, provider);

        String sha = sha256(request.getContent());
        String token = sha256(String.join("\n", sha, contacts.name(), canonical(request.getMapping()),
                companies == null ? "" : companies.name(),
                companies == null ? "" : canonical(request.getCompanyMapping()), provider)
                .getBytes(StandardCharsets.UTF_8));

        return new Prepared(sha, token, provider, contacts.name(), classify(parsed.rows()), parsed.companyJoin());
    }

    private List<Assessed> classify(List<ProspectRowParser.ParsedRow> rows) {

        List<ProspectMatcher.Contact> incoming = rows.stream()
                .filter(ProspectRowParser.ParsedRow::valid)
                .map(r -> ProspectMatcher.Contact.of(ProspectMatcher.Source.FILE_ROW, r.rowNumber(), r.prospect()))
                .toList();

        ProspectMatcher.Index index = new ProspectMatcher.Index();
        candidateLoader.prospects(incoming).forEach(index::add);
        candidateLoader.crm(incoming).forEach(index::add);

        List<Assessed> out = new ArrayList<>();

        for (ProspectRowParser.ParsedRow row : rows) {

            if (!row.valid()) {
                out.add(new Assessed(row, Classification.INVALID, List.of()));
                continue;
            }

            ProspectMatcher.Contact contact = ProspectMatcher.Contact.of(
                    ProspectMatcher.Source.FILE_ROW, row.rowNumber(), row.prospect());
            List<ProspectMatcher.Match> matches = index.matches(contact);
            Classification classification = classificationOf(matches);

            out.add(new Assessed(row, classification, matches));

            // later rows are also compared with this one
            if (classification != Classification.CONFIRMED_DUPLICATE) {
                index.add(contact);
            }
        }

        return out;
    }

    private static Classification classificationOf(List<ProspectMatcher.Match> matches) {
        if (matches.isEmpty()) {
            return Classification.NEW;
        }
        return matches.get(0).level() == ProspectMatcher.Level.CONFIRMED
                ? Classification.CONFIRMED_DUPLICATE : Classification.POSSIBLE_MATCH;
    }

    // ---- step 3: import -------------------------------------------------------

    public BatchDetail confirm(ProspectImportRequest request) {

        if (request.getSubmissionId() == null || !request.getSubmissionId().matches("[0-9a-fA-F-]{36}")) {
            throw new IllegalArgumentException("Preview the file before importing it.");
        }

        TransactionTemplate tx = new TransactionTemplate(transactionManager);

        // validated and matched again: the CRM may have changed since the preview
        Prepared prepared = tx.execute(status -> prepare(request));

        if (!prepared.fileSha256().equals(request.getFileSha256())
                || !prepared.reviewToken().equals(request.getReviewToken())) {
            throw new ProspectConflictException(ProspectConflictException.PREVIEW_OUTDATED,
                    "The file, sheet, column mapping or source changed after the preview. Preview it again.");
        }

        if (!request.isAcknowledgeRepeat() && !previousImports(prepared.fileSha256()).isEmpty()) {
            throw new ProspectConflictException(ProspectConflictException.REPEAT_UPLOAD,
                    "This exact file has been imported before. Confirm that you want to import it again.");
        }

        Employee admin = currentUserService.getCurrentEmployee();
        Long assigneeId = request.getAssignedEmployeeId() != null ? request.getAssignedEmployeeId() : admin.getId();

        if (!employeeRepository.existsById(assigneeId)) {
            throw new ResourceNotFoundException("Employee not found");
        }

        Long batchId = createBatch(tx, request, prepared, admin);

        Set<Integer> approved = request.getApprovedRows() == null
                ? Set.of() : new HashSet<>(request.getApprovedRows());

        List<ReportRow> report = new ArrayList<>();
        int created = 0;

        for (Assessed a : prepared.rows()) {

            ReportRow skipped = skipReason(a, a.classification(), a.matches(), approved);

            if (skipped == null) {
                skipped = saveRow(tx, a, approved, batchId, assigneeId);
            }

            if (skipped == null) {
                created++;
            } else {
                report.add(skipped);
            }
        }

        finishBatch(tx, batchId, prepared.rows().size(), created, report);

        return batch(batchId);
    }

    private Long createBatch(TransactionTemplate tx, ProspectImportRequest request, Prepared prepared,
                             Employee admin) {

        if (batchRepository.existsBySubmissionId(request.getSubmissionId())) {
            throw alreadySubmitted();
        }

        String fileName = request.getFileName().replaceAll("[\\p{Cntrl}]", " ");
        if (fileName.length() > 255) {
            fileName = fileName.substring(fileName.length() - 255);
        }

        ProspectImportBatch batch = ProspectImportBatch.builder()
                .fileName(fileName)
                .fileSha256(prepared.fileSha256())
                .submissionId(request.getSubmissionId())
                .provider(prepared.provider())
                .sheetName(prepared.sheetName())
                .status(ProspectImportStatus.IN_PROGRESS)
                .importedByName(admin.getName())
                .rowsRead(prepared.rows().size())
                .createdAt(LocalDateTime.now())
                .build();

        try {
            return tx.execute(status -> {
                batch.setImportedBy(employeeRepository.getReferenceById(admin.getId()));
                return batchRepository.saveAndFlush(batch).getId();
            });
        } catch (DataIntegrityViolationException e) {
            // the same submission arrived twice at the same moment
            throw alreadySubmitted();
        }
    }

    private static ProspectConflictException alreadySubmitted() {
        return new ProspectConflictException(ProspectConflictException.ALREADY_SUBMITTED,
                "This import was already submitted. Open the import history to see its result.");
    }

    // Why a row is not imported, or null to import it. Reasons name rows and
    // record ids, never contact details.
    private static ReportRow skipReason(Assessed a, Classification classification,
                                        List<ProspectMatcher.Match> matches, Set<Integer> approved) {

        int row = a.row().rowNumber();

        return switch (classification) {
            case INVALID -> new ReportRow(row, "INVALID", String.join(" ", a.row().errors()));
            case CONFIRMED_DUPLICATE -> new ReportRow(row, "DUPLICATE", describe(matches.get(0)));
            case POSSIBLE_MATCH -> approved.contains(row) ? null
                    : new ReportRow(row, "NEEDS_REVIEW", "Possible match, not selected: " + describe(matches.get(0)));
            case NEW -> null;
        };
    }

    private static String describe(ProspectMatcher.Match match) {
        String what = switch (match.with().source()) {
            case FILE_ROW -> "row " + match.with().id() + " of this file";
            case PROSPECT -> "prospect #" + match.with().id();
            case LEAD -> "lead #" + match.with().id();
            case CUSTOMER -> "customer #" + match.with().id();
            case OPPORTUNITY -> "the contact of opportunity #" + match.with().id();
        };
        return match.reason() + " (" + what + ").";
    }

    // Saves one row in its own transaction. Returns null when created, otherwise
    // why it was not.
    private ReportRow saveRow(TransactionTemplate tx, Assessed a, Set<Integer> approved,
                              Long batchId, Long assigneeId) {

        Prospect prospect = a.row().prospect();
        ProspectMatcher.Contact contact = ProspectMatcher.Contact.of(
                ProspectMatcher.Source.FILE_ROW, a.row().rowNumber(), prospect);

        try {
            return tx.execute(status -> {

                identityLocks.lock(contact.identityKeys());

                // anything saved since the preview, including by another import
                ProspectMatcher.Index existing = new ProspectMatcher.Index();
                candidateLoader.prospectsForSave(contact).forEach(existing::add);
                List<ProspectMatcher.Match> matches = existing.matches(contact);

                if (!matches.isEmpty()) {
                    ReportRow skipped = skipReason(a, classificationOf(matches), matches, approved);
                    if (skipped != null) {
                        return skipped;
                    }
                }

                prospect.setOutreachStatus(ProspectStatus.UNCONTACTED);
                prospect.setImportBatch(batchRepository.getReferenceById(batchId));
                prospect.setAssignedEmployee(employeeRepository.getReferenceById(assigneeId));
                prospectRepository.saveAndFlush(prospect);
                return null;
            });
        } catch (RuntimeException e) {
            // no row content in the log
            log.error("Prospect import batch {}: row {} could not be saved ({})",
                    batchId, a.row().rowNumber(), e.getClass().getSimpleName());
            return new ReportRow(a.row().rowNumber(), "FAILED", "The row could not be saved. Import it again.");
        } finally {
            // keeps a long import light, and drops anything a failed row left behind
            entityManager.clear();
        }
    }

    private void finishBatch(TransactionTemplate tx, Long batchId, int rowsRead, int created,
                             List<ReportRow> report) {

        Map<String, Integer> counts = new TreeMap<>();
        report.forEach(r -> counts.merge(r.outcome(), 1, Integer::sum));

        String json = writeReport(report);

        tx.executeWithoutResult(status -> {
            ProspectImportBatch batch = batchRepository.findById(batchId).orElseThrow();
            batch.setRowsRead(rowsRead);
            batch.setCreatedCount(created);
            batch.setDuplicateCount(counts.getOrDefault("DUPLICATE", 0));
            batch.setReviewSkippedCount(counts.getOrDefault("NEEDS_REVIEW", 0));
            batch.setInvalidCount(counts.getOrDefault("INVALID", 0));
            batch.setFailedCount(counts.getOrDefault("FAILED", 0));
            batch.setRowReport(json);
            batch.setStatus(batch.getInvalidCount() + batch.getFailedCount() > 0
                    ? ProspectImportStatus.COMPLETED_WITH_ERRORS : ProspectImportStatus.COMPLETED);
            batch.setCompletedAt(LocalDateTime.now());
            batchRepository.save(batch);
        });
    }

    // ---- history ----------------------------------------------------------------

    public PageResponse<BatchSummary> batches(int page, int size) {

        Page<ProspectImportBatch> result = batchRepository.findAllByOrderByCreatedAtDescIdDesc(
                PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100)));

        return new PageResponse<>(result.getContent().stream().map(ProspectImportService::summary).toList(),
                result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages());
    }

    public BatchDetail batch(Long id) {

        ProspectImportBatch batch = batchRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Import not found"));

        return new BatchDetail(summary(batch), prospectRepository.countByImportBatch_Id(id),
                readReport(batch.getRowReport()));
    }

    private static BatchSummary summary(ProspectImportBatch b) {
        return new BatchSummary(b.getId(), b.getFileName(), b.getProvider(), b.getSheetName(), b.getStatus().name(),
                b.getImportedByName(), b.getCreatedAt(), b.getCompletedAt(), b.getRowsRead(), b.getCreatedCount(),
                b.getDuplicateCount(), b.getReviewSkippedCount(), b.getInvalidCount(), b.getFailedCount());
    }

    private List<PreviousImport> previousImports(String sha) {
        return batchRepository.findByFileSha256OrderByCreatedAtDesc(sha).stream()
                .map(b -> new PreviousImport(b.getId(), b.getFileName(), b.getCreatedAt(), b.getImportedByName(),
                        b.getCreatedCount()))
                .toList();
    }

    private static String writeReport(List<ReportRow> report) {
        try {
            return JSON.writeValueAsString(report.stream().map(r -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("rowNumber", r.rowNumber());
                m.put("outcome", r.outcome());
                m.put("reason", r.reason());
                return m;
            }).toList());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not write the import report.", e);
        }
    }

    private static List<ReportRow> readReport(String json) {
        if (json == null) {
            return List.of();
        }
        try {
            return JSON.readValue(json, new TypeReference<List<ReportRow>>() {
            });
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not read the import report.", e);
        }
    }

    private static String sheetNames(List<SpreadsheetReader.Sheet> sheets) {
        return String.join(", ", sheets.stream().map(SpreadsheetReader.Sheet::name).toList());
    }

    private static SpreadsheetReader.Sheet sheet(List<SpreadsheetReader.Sheet> sheets, String name) {
        if ((name == null || name.isBlank()) && sheets.size() == 1) {
            return sheets.get(0);
        }
        return sheets.stream().filter(s -> s.name().equals(name)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Choose a sheet: " + sheetNames(sheets)));
    }

    private static String canonical(Map<String, Integer> mapping) {
        if (mapping == null) {
            return "";
        }
        Map<String, Integer> sorted = new TreeMap<>(mapping);
        sorted.values().removeIf(java.util.Objects::isNull);
        return sorted.toString();
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
