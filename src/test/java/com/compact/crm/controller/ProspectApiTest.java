package com.compact.crm.controller;

import com.compact.crm.entity.Customer;
import com.compact.crm.entity.Employee;
import com.compact.crm.entity.Prospect;
import com.fasterxml.jackson.databind.JsonNode;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

// Admin-only access, import, listing, editing, history, assignment and export.
// All data is made up.
class ProspectApiTest extends ProspectTestSupport {

    private static final String THREE =
            HEADER
            + "Asha,Rao,Facility Manager,Acme,asha@acme.test,9876500101,https://linkedin.com/in/asha-t,022 4000 1000,Pune,Maharashtra\n"
            + "Vikram,Shah,IT Head,Acme,vikram@acme.test,,https://linkedin.com/in/vikram-t,022 4000 1000,Pune,Maharashtra\n"
            + "Noor,Khan,Engineer,Beta Works,,,,,Mumbai,Maharashtra\n";

    // ---------- access ----------

    @Test
    void everyEndpoint_isRefusedToOtherRoles_andToAnonymousCallers() {

        importCsv(THREE);
        Long id = prospectNamed("Asha Rao").getId();

        record Call(HttpMethod method, String url, Object body) {
        }
        List<Call> calls = List.of(
                new Call(HttpMethod.GET, "/api/prospects", null),
                new Call(HttpMethod.GET, "/api/prospects/" + id, null),
                new Call(HttpMethod.PUT, "/api/prospects/" + id, Map.of("version", 0)),
                new Call(HttpMethod.POST, "/api/prospects/" + id + "/activities", Map.of("type", "NOTE", "details", "x")),
                new Call(HttpMethod.GET, "/api/prospects/summary", null),
                new Call(HttpMethod.GET, "/api/prospects/filter-options", null),
                new Call(HttpMethod.POST, "/api/prospects/bulk-assign",
                        Map.of("ids", List.of(id), "assignedEmployeeId", 1)),
                new Call(HttpMethod.POST, "/api/prospects/import/analyze", fileRequest(THREE)),
                new Call(HttpMethod.POST, "/api/prospects/import/preview", fileRequest(THREE)),
                new Call(HttpMethod.POST, "/api/prospects/import/confirm", fileRequest(THREE)),
                // even an invalid body must not get as far as validation
                new Call(HttpMethod.POST, "/api/prospects/bulk-assign", Map.of()),
                new Call(HttpMethod.GET, "/api/prospects/import-batches", null),
                new Call(HttpMethod.GET, "/api/prospects/import-batches/1", null),
                new Call(HttpMethod.GET, "/api/prospects/export", null),
                new Call(HttpMethod.POST, "/api/prospects/export", null),
                new Call(HttpMethod.GET, "/api/prospects/" + id + "/conversion-draft", null),
                new Call(HttpMethod.POST, "/api/prospects/" + id + "/convert", Map.of()));

        long before = prospectRepository.count();

        for (Call c : calls) {
            for (Employee other : List.of(manager, staff)) {
                Reply reply = call(request(c.method(), c.url()), other, c.body());
                assertThat(reply.status()).as("%s %s as %s", c.method(), c.url(), other.getEmail()).isEqualTo(403);
                assertThat(String.valueOf(reply.body())).doesNotContain("Asha").doesNotContain("acme.test");
            }
            assertThat(call(request(c.method(), c.url()), null, c.body()).status())
                    .as("%s %s anonymous", c.method(), c.url()).isEqualTo(401);
        }

        assertThat(prospectRepository.count()).isEqualTo(before);
        assertThat(batchRepository.count()).isEqualTo(1);
    }

    // ---------- import ----------

    @Test
    void preview_createsNothing_andConfirmCreatesTheRows_withProvenance() {

        JsonNode[] preview = new JsonNode[1];
        Map<String, Object> request = previewed(THREE, preview);

        assertThat(prospectRepository.count()).isZero();
        assertThat(batchRepository.count()).isZero();
        assertThat(preview[0].at("/counts/rowsRead").asInt()).isEqualTo(3);
        assertThat(preview[0].at("/counts/newRows").asInt()).isEqualTo(3);

        JsonNode report = ok(adminPost("/api/prospects/import/confirm", request));

        assertThat(report.at("/batch/createdCount").asInt()).isEqualTo(3);
        assertThat(report.at("/batch/status").asText()).isEqualTo("COMPLETED");
        assertThat(report.at("/recordsPresent").asInt()).isEqualTo(3);

        Prospect asha = prospectNamed("Asha Rao");
        assertThat(asha.getAssignedEmployee()).isNotNull();
        assertThat(asha.getProvider()).isEqualTo("Apollo");
        assertThat(asha.getOutreachStatus().name()).isEqualTo("UNCONTACTED");
        // no email, no LinkedIn: still imported
        assertThat(prospectNamed("Noor Khan").getEmail()).isNull();
        assertThat(followUpRepository.count()).isZero();

        JsonNode history = adminGet("/api/prospects/import-batches");
        assertThat(history.at("/content/0/fileName").asText()).isEqualTo("prospects.csv");
        assertThat(adminGet("/api/prospects/import-batches/" + report.at("/batch/id").asLong())
                .at("/batch/createdCount").asInt()).isEqualTo(3);
    }

    @Test
    void duplicates_areFoundInTheFile_prospects_leads_andCustomers_andPossibleOnesNeedApproval() {

        importCsv(HEADER + "Asha,Rao,Facility Manager,Acme,asha@acme.test,,,,,\n");
        existingLead("Gamma", "Ravi Iyer", "ravi@gamma.test", "9876500201");
        customerRepository.save(Customer.builder().companyName("Delta").contactPerson("Meera Nair")
                .email("meera@delta.test").phone("9876500301").assignedEmployee(admin).build());

        String file = HEADER
                + "Asha,Rao,Facility Manager,Acme,ASHA@acme.test,,,,,\n"          // 2 existing prospect
                + "Ravi,Iyer,Buyer,Gamma,ravi@gamma.test,,,,,\n"                  // 3 existing lead
                + "Meera,Nair,Buyer,Delta,meera@delta.test,,,,,\n"                // 4 existing customer
                + "Sam,Roy,Buyer,Delta,meera@delta.test,,,,,\n"                   // 5 shared address
                + "Priya,Sen,Ops,Omega,priya@omega.test,,,022 4000 9999,,\n"      // 6 new
                + "Priya,Sen,Ops,Omega,priya@omega.test,,,022 4000 9999,,\n"      // 7 repeat in file
                + "Karan,Mehta,Ops,Omega,karan@omega.test,,,022 4000 9999,,\n"    // 8 same company + switchboard
                + ",,,Omega,x@omega.test,,,,,\n"                                  // 9 invalid
                + "Neha,Jain,Ops,Gamma,neha@other.test,9876500201,,,,\n";         // 10 same phone as the lead

        JsonNode[] preview = new JsonNode[1];
        Map<String, Object> request = previewed(file, preview);

        Map<Integer, String> classes = new java.util.TreeMap<>();
        preview[0].get("rows").forEach(r -> classes.put(r.get("rowNumber").asInt(), r.get("classification").asText()));

        assertThat(classes).containsExactlyInAnyOrderEntriesOf(Map.of(
                2, "CONFIRMED_DUPLICATE", 3, "CONFIRMED_DUPLICATE", 4, "CONFIRMED_DUPLICATE",
                5, "POSSIBLE_MATCH", 6, "NEW", 7, "CONFIRMED_DUPLICATE", 8, "NEW", 9, "INVALID",
                10, "POSSIBLE_MATCH"));
        assertThat(preview[0].at("/rows/1/matches/0/source").asText()).isEqualTo("LEAD");
        assertThat(preview[0].at("/rows/2/matches/0/source").asText()).isEqualTo("CUSTOMER");
        assertThat(preview[0].at("/rows/5/matches/0/source").asText()).isEqualTo("FILE_ROW");

        // approve one possible match; asking for a confirmed duplicate changes nothing
        request.put("approvedRows", List.of(5, 3));
        JsonNode report = ok(adminPost("/api/prospects/import/confirm", request));

        assertThat(report.at("/batch/createdCount").asInt()).isEqualTo(3);
        assertThat(report.at("/batch/duplicateCount").asInt()).isEqualTo(4);
        assertThat(report.at("/batch/reviewSkippedCount").asInt()).isEqualTo(1);
        assertThat(report.at("/batch/invalidCount").asInt()).isEqualTo(1);
        assertThat(report.at("/batch/status").asText()).isEqualTo("COMPLETED_WITH_ERRORS");
        assertThat(report.get("rows")).hasSize(6);
        // the stored report names records, not contact details
        assertThat(report.get("rows").toString()).doesNotContain("@");
        assertThat(prospectRepository.findAll()).extracting(Prospect::getFullName)
                .containsExactlyInAnyOrder("Asha Rao", "Sam Roy", "Priya Sen", "Karan Mehta");
        // nothing existing was overwritten
        assertThat(leadRepository.findAll()).singleElement()
                .satisfies(l -> assertThat(l.getContactPerson()).isEqualTo("Ravi Iyer"));
    }

    @Test
    void aRepeatedUpload_needsAcknowledgement_andThenSkipsEverything() {

        importCsv(THREE);

        JsonNode[] preview = new JsonNode[1];
        Map<String, Object> again = previewed(THREE, preview);
        assertThat(preview[0].get("previousImports")).hasSize(1);
        // including the row without email or LinkedIn: same name, company and job title
        assertThat(preview[0].at("/counts/confirmedDuplicates").asInt()).isEqualTo(3);
        assertThat(preview[0].at("/counts/newRows").asInt()).isZero();

        Reply refused = adminPost("/api/prospects/import/confirm", again);
        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.body().get("error").asText()).isEqualTo("IMPORT_REPEAT_UPLOAD");

        again.put("acknowledgeRepeat", true);
        assertThat(ok(adminPost("/api/prospects/import/confirm", again)).at("/batch/createdCount").asInt()).isZero();
        assertThat(prospectRepository.count()).isEqualTo(3);

        // the same submission cannot run twice
        Reply twice = adminPost("/api/prospects/import/confirm", again);
        assertThat(twice.status()).isEqualTo(409);
        assertThat(twice.body().get("error").asText()).isEqualTo("IMPORT_ALREADY_SUBMITTED");
    }

    @Test
    void confirm_refusesAFileOrMappingThatWasNotPreviewed() {

        Map<String, Object> request = previewed(THREE, null);

        Map<String, Object> otherFile = new java.util.LinkedHashMap<>(request);
        otherFile.put("content", (THREE + "Extra,Person,,Acme,,,,,,\n").getBytes(StandardCharsets.UTF_8));
        Map<String, Object> otherProvider = new java.util.LinkedHashMap<>(request);
        otherProvider.put("provider", "Someone Else");

        for (Map<String, Object> changed : List.of(otherFile, otherProvider)) {
            Reply reply = adminPost("/api/prospects/import/confirm", changed);
            assertThat(reply.status()).isEqualTo(409);
            assertThat(reply.body().get("error").asText()).isEqualTo("IMPORT_PREVIEW_OUTDATED");
        }
        assertThat(prospectRepository.count()).isZero();
    }

    @Test
    void aRowThatBecameADuplicateAfterThePreview_isNotCreated() {

        Map<String, Object> first = previewed(THREE, null);
        Map<String, Object> second = previewed(THREE, null);
        ok(adminPost("/api/prospects/import/confirm", first));

        second.put("acknowledgeRepeat", true);
        assertThat(ok(adminPost("/api/prospects/import/confirm", second)).at("/batch/createdCount").asInt()).isZero();
        assertThat(prospectRepository.count()).isEqualTo(3);
    }

    @Test
    void concurrentImportsOfTheSamePeople_createEachPersonOnce() throws Exception {

        int rows = 40;
        StringBuilder csv = new StringBuilder(HEADER);
        for (int i = 0; i < rows; i++) {
            csv.append("Person").append(i).append(",Test,Manager,Company ").append(i)
                    .append(",p").append(i).append("@co.test,,,,,\n");
        }

        List<Map<String, Object>> requests = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            // different bytes (a trailing blank line each), the same people
            Map<String, Object> r = previewed(csv + "\n".repeat(i), null);
            r.put("acknowledgeRepeat", true);
            r.put("submissionId", UUID.randomUUID().toString());
            requests.add(r);
        }

        ExecutorService pool = Executors.newFixedThreadPool(requests.size());
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<CompletableFuture<Reply>> running = requests.stream()
                    .map(r -> CompletableFuture.supplyAsync(() -> {
                        try {
                            start.await();
                        } catch (InterruptedException e) {
                            throw new IllegalStateException(e);
                        }
                        return adminPost("/api/prospects/import/confirm", r);
                    }, pool))
                    .toList();
            start.countDown();

            int created = 0;
            int failed = 0;
            for (CompletableFuture<Reply> f : running) {
                JsonNode body = ok(f.get(120, java.util.concurrent.TimeUnit.SECONDS));
                created += body.at("/batch/createdCount").asInt();
                failed += body.at("/batch/failedCount").asInt();
            }

            assertThat(failed).isZero();
            assertThat(created).isEqualTo(rows);
            assertThat(prospectRepository.count()).isEqualTo(rows);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void anUnknownAssignee_andABadFile_createNothing() {

        Map<String, Object> request = previewed(THREE, null);
        request.put("assignedEmployeeId", 999999);
        assertThat(adminPost("/api/prospects/import/confirm", request).status()).isEqualTo(404);

        Map<String, Object> bad = fileRequest("x");
        bad.put("fileName", "notes.txt");
        assertThat(adminPost("/api/prospects/import/analyze", bad).status()).isEqualTo(400);

        assertThat(prospectRepository.count()).isZero();
        assertThat(batchRepository.count()).isZero();
    }

    // ---------- list ----------

    @Test
    void listing_pagesSortsSearchesAndCombinesFilters_overTheWholeDataset() {

        importCsv(THREE);
        // an unassigned prospect must not drop out of a sort by assignee
        Prospect noor = prospectNamed("Noor Khan");
        noor.setAssignedEmployee(null);
        prospectRepository.save(noor);

        JsonNode page = adminGet("/api/prospects?size=2&page=0&sortBy=name&sortDir=asc");
        assertThat(page.get("totalElements").asInt()).isEqualTo(3);
        assertThat(page.get("totalPages").asInt()).isEqualTo(2);
        assertThat(page.get("content").findValuesAsText("fullName")).containsExactly("Asha Rao", "Noor Khan");

        assertThat(adminGet("/api/prospects?sortBy=assignedEmployee&sortDir=asc").get("totalElements").asInt())
                .isEqualTo(3);
        assertThat(adminGet("/api/prospects?sortBy=assignedEmployee&sortDir=asc").get("content")).hasSize(3);
        // an unknown sort key is ignored rather than reaching the query
        assertThat(adminGet("/api/prospects?sortBy=sourceData").get("totalElements").asInt()).isEqualTo(3);

        assertThat(names("search=9876500101")).containsExactly("Asha Rao");
        assertThat(names("search=beta")).containsExactly("Noor Khan");
        assertThat(names("search=linkedin.com/in/vikram")).containsExactly("Vikram Shah");
        assertThat(names("search=%25")).isEmpty();
        assertThat(names("company=acme&hasEmail=YES&jobTitle=manager")).containsExactly("Asha Rao");
        assertThat(names("hasEmail=NO")).containsExactly("Noor Khan");
        assertThat(names("hasLinkedin=YES&location=pune")).containsExactlyInAnyOrder("Asha Rao", "Vikram Shah");
        assertThat(names("provider=Apollo&outreachStatus=UNCONTACTED&outreachStatus=CONTACTED")).hasSize(3);
        assertThat(names("provider=Other")).isEmpty();
        assertThat(names("conversion=CONVERTED")).isEmpty();
        assertThat(names("assignedEmployeeId=" + admin.getId())).hasSize(2);
        assertThat(names("createdFrom=2000-01-01&createdTo=2000-01-02")).isEmpty();

        assertThat(adminGet("/api/prospects/filter-options").get("providers").get(0).asText()).isEqualTo("Apollo");
    }

    private List<String> names(String query) {
        return adminGet("/api/prospects?" + query).get("content").findValuesAsText("fullName");
    }

    // ---------- editing and history ----------

    @Test
    void anEdit_changesOnlyWhatIsSent_andAStaleFormIsRejected() {

        importCsv(THREE);
        Long id = prospectNamed("Asha Rao").getId();
        long version = adminGet("/api/prospects/" + id).get("version").asLong();

        JsonNode updated = ok(adminPut("/api/prospects/" + id, Map.of(
                "version", version,
                "fields", Map.of("jobTitle", "Head of Facilities", "state", ""),
                "nextAction", "Send the brochure")));

        assertThat(updated.at("/fields/jobTitle").asText()).isEqualTo("Head of Facilities");
        assertThat(updated.at("/fields/state").isNull()).isTrue();
        assertThat(updated.at("/fields/email").asText()).isEqualTo("asha@acme.test");
        assertThat(updated.at("/summary/nextAction").asText()).isEqualTo("Send the brochure");
        assertThat(updated.at("/activities/0/type").asText()).isEqualTo("EDIT");
        assertThat(updated.at("/provenance/fileName").asText()).isEqualTo("prospects.csv");

        Reply stale = adminPut("/api/prospects/" + id, Map.of("version", version, "nextAction", "other"));
        assertThat(stale.status()).isEqualTo(409);
        assertThat(stale.body().get("error").asText()).isEqualTo("PROSPECT_CHANGED");

        long current = updated.get("version").asLong();
        assertThat(adminPut("/api/prospects/" + id, Map.of("version", current,
                "fields", Map.of("email", "broken"))).status()).isEqualTo(400);
        assertThat(adminPut("/api/prospects/" + id, Map.of("version", current,
                "fields", Map.of("fullName", ""))).status()).isEqualTo(400);
        assertThat(adminPut("/api/prospects/" + id, Map.of("version", current,
                "fields", Map.of("companyName", "", "email", "", "linkedinUrl", ""))).status()).isEqualTo(400);
        assertThat(prospectNamed("Asha Rao").getCompanyName()).isEqualTo("Acme");
    }

    @Test
    void notesAndOutreach_updateStatusAndLastContacted_withoutAnyFollowUp() {

        importCsv(THREE);
        Long id = prospectNamed("Noor Khan").getId();
        String url = "/api/prospects/" + id + "/activities";

        JsonNode noted = ok(adminPost(url, Map.of("type", "NOTE", "details", "Met at an expo")));
        assertThat(noted.at("/summary/outreachStatus").asText()).isEqualTo("UNCONTACTED");
        assertThat(noted.at("/summary/lastContactedAt").isNull()).isTrue();

        // a prospect with no email can be contacted another way
        JsonNode contacted = ok(adminPost(url, Map.of("type", "OUTREACH", "channel", "LINKEDIN",
                "details", "Connection request sent")));
        assertThat(contacted.at("/summary/outreachStatus").asText()).isEqualTo("CONTACTED");
        assertThat(contacted.at("/summary/lastContactedAt").isNull()).isFalse();

        JsonNode interested = ok(adminPost(url, Map.of("type", "OUTREACH", "channel", "PHONE",
                "details", "Wants a quote", "outreachStatus", "INTERESTED")));
        assertThat(interested.at("/summary/outreachStatus").asText()).isEqualTo("INTERESTED");

        long version = interested.get("version").asLong();
        assertThat(adminPut("/api/prospects/" + id,
                Map.of("version", version, "outreachStatus", "UNCONTACTED")).status()).isEqualTo(400);
        assertThat(adminPost(url, Map.of("type", "OUTREACH", "details", "no channel")).status()).isEqualTo(400);
        assertThat(adminPost(url, Map.of("type", "OUTREACH", "channel", "PHONE", "details", "x",
                "occurredAt", "2099-01-01T10:00:00")).status()).isEqualTo(400);
        assertThat(adminPost(url, Map.of("type", "CONVERSION", "details", "forged")).status()).isEqualTo(400);

        assertThat(followUpRepository.count()).isZero();
    }

    @Test
    void summaryAndBulkAssignment_coverTheWholeDataset() {

        importCsv(THREE);
        ok(adminPost("/api/prospects/" + prospectNamed("Asha Rao").getId() + "/activities",
                Map.of("type", "OUTREACH", "channel", "EMAIL", "details", "Intro")));

        JsonNode summary = adminGet("/api/prospects/summary");
        assertThat(summary.get("total").asInt()).isEqualTo(3);
        assertThat(summary.get("uncontacted").asInt()).isEqualTo(2);
        assertThat(summary.get("contacted").asInt()).isEqualTo(1);
        assertThat(summary.get("converted").asInt()).isZero();

        List<Long> ids = prospectRepository.findAll().stream().map(Prospect::getId).toList();
        List<Long> withUnknown = new ArrayList<>(ids);
        withUnknown.add(999999L);

        // an admin may assign to anyone
        JsonNode result = ok(adminPost("/api/prospects/bulk-assign",
                Map.of("ids", withUnknown, "assignedEmployeeId", staff.getId())));
        assertThat(result.get("succeededIds")).hasSize(3);
        assertThat(result.get("skippedIds")).hasSize(1);
        assertThat(adminGet("/api/prospects?assignedEmployeeId=" + staff.getId()).get("totalElements").asInt())
                .isEqualTo(3);
    }

    // ---------- regressions found in the pre-deployment audit ----------

    @org.springframework.beans.factory.annotation.Autowired
    private com.compact.crm.service.prospect.ProspectCandidateLoader candidateLoader;

    @Test
    void filterValuesContainingCommas_matchWhole_andRepeatedValuesStillMeanAnyOfThem() throws Exception {

        importCsv(HEADER + "Asha,Rao,T,Acme,asha@c.test,,,,,\n");
        Prospect comma = prospectNamed("Asha Rao");
        comma.setProvider("Acme Data, Inc");
        comma.setEmailStatus("Verified, catch-all");
        comma.setSeniority("Head, Operations");
        prospectRepository.save(comma);
        importCsv(HEADER + "Noor,Khan,T,Beta,noor@c.test,,,,,\n");

        for (String[] filter : List.of(new String[]{"provider", "Acme Data, Inc"},
                new String[]{"emailStatus", "Verified, catch-all"}, new String[]{"seniority", "Head, Operations"})) {

            JsonNode found = ok(call(get("/api/prospects").param(filter[0], filter[1]), admin, null));
            assertThat(found.get("content").findValuesAsText("fullName")).as(filter[0]).containsExactly("Asha Rao");

            String csv = call(get("/api/prospects/export").param("format", "csv").param(filter[0], filter[1]),
                    admin, null).result().getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertThat(csv).as("export " + filter[0]).contains("Asha Rao").doesNotContain("Noor Khan");
        }

        assertThat(ok(call(get("/api/prospects").param("provider", "Acme Data, Inc", "Apollo"), admin, null))
                .get("totalElements").asInt()).isEqualTo(2);
    }

    private JsonNode edit(Long id, Map<String, Object> change) {
        Map<String, Object> body = new java.util.LinkedHashMap<>(change);
        body.put("version", adminGet("/api/prospects/" + id).get("version").asLong());
        return ok(adminPut("/api/prospects/" + id, body));
    }

    @Test
    void changingTheEmail_clearsTheOldVerificationStatus_unlessANewOneIsGiven() {

        importCsv("Full Name,Company Name,Email,Email Status\nAsha Rao,Acme,asha@s.test,Verified\n");
        Long id = prospectNamed("Asha Rao").getId();

        // only the capitalisation changed: still the same address
        JsonNode same = edit(id, Map.of("fields", Map.of("email", "Asha@S.test")));
        assertThat(same.at("/fields/emailStatus").asText()).isEqualTo("Verified");

        // an unrelated edit keeps it
        assertThat(edit(id, Map.of("fields", Map.of("jobTitle", "Lead"))).at("/fields/emailStatus").asText())
                .isEqualTo("Verified");

        JsonNode changed = edit(id, Map.of("fields", Map.of("email", "new@s.test")));
        assertThat(changed.at("/fields/emailStatus").isNull()).isTrue();
        assertThat(changed.get("activities").toString()).contains("Verified").contains("cleared");

        // a status supplied together with the new address is kept
        JsonNode given = edit(id, Map.of("fields", Map.of("email", "third@s.test", "emailStatus", "Extrapolated")));
        assertThat(given.at("/fields/emailStatus").asText()).isEqualTo("Extrapolated");

        // re-sending the old status with a new address does not keep it
        JsonNode resent = edit(id, Map.of("fields", Map.of("emailStatus", "Extrapolated", "email", "fourth@s.test")));
        assertThat(resent.at("/fields/emailStatus").isNull()).isTrue();

        // removing the address removes its status
        edit(id, Map.of("fields", Map.of("emailStatus", "Verified")));
        assertThat(edit(id, Map.of("fields", Map.of("email", ""))).at("/fields/emailStatus").isNull()).isTrue();
    }

    @Test
    void aProspectCanBeUnassigned_andAnOmittedAssigneeStillMeansNoChange() {

        importCsv(THREE);
        Long id = prospectNamed("Asha Rao").getId();

        assertThat(edit(id, Map.of("nextAction", "x")).at("/summary/assignedEmployeeId").asLong())
                .isEqualTo(admin.getId());

        JsonNode unassigned = edit(id, Map.of("unassign", true));
        assertThat(unassigned.at("/summary/assignedEmployeeId").isNull()).isTrue();
        assertThat(unassigned.get("activities").toString()).contains("Unassigned (was Prospect Admin)");

        // repeating it records nothing new
        assertThat(edit(id, Map.of("unassign", true)).get("activities")).hasSameSizeAs(unassigned.get("activities"));

        long version = adminGet("/api/prospects/" + id).get("version").asLong();
        assertThat(adminPut("/api/prospects/" + id,
                Map.of("version", version, "unassign", true, "assignedEmployeeId", staff.getId())).status())
                .isEqualTo(400);

        // conversion then proposes the signed-in administrator
        assertThat(adminGet("/api/prospects/" + id + "/conversion-draft").at("/draft/assignedEmployeeId").asLong())
                .isEqualTo(admin.getId());
    }

    // The check made while each row is saved must not load a whole company.
    @Test
    void theSaveTimeDuplicateCheck_loadsOnlySameNamedPeopleOfACompany() {

        StringBuilder csv = new StringBuilder("Full Name,Company Name,Email\n");
        for (int i = 0; i < 40; i++) {
            csv.append("Colleague").append(i).append(" Zed,Big Co,c").append(i).append("@big.test\n");
        }
        csv.append("Asha Rao,Big Co,asha@big.test\n");
        importCsv(csv.toString());

        Prospect incoming = new Prospect();
        incoming.setFullName("Rao, Asha");
        incoming.setCompanyName("BIG  CO");
        incoming.refreshKeys();
        var contact = com.compact.crm.service.prospect.ProspectMatcher.Contact.of(
                com.compact.crm.service.prospect.ProspectMatcher.Source.FILE_ROW, 2, incoming);

        var candidates = candidateLoader.prospectsForSave(contact);

        assertThat(candidates).extracting(c -> c.name()).containsExactly("Asha Rao");
        // and it still finds the reordered name as a possible duplicate
        assertThat(com.compact.crm.service.prospect.ProspectMatcher.compare(contact, candidates.get(0))).isPresent();
    }

    // ---------- export ----------

    @Test
    void export_followsFiltersAndSelection_andCsvCannotRunFormulas() throws Exception {

        importCsv(HEADER
                + "Asha,Rao,=HYPERLINK(1),Acme,asha@acme.test,+91 98765 00101,,,,\n"
                + "Noor,Khan,Engineer,Beta,,,,,,\n");

        Reply all = call(get("/api/prospects/export"), admin, null);
        assertThat(all.status()).isEqualTo(200);
        try (XSSFWorkbook book = new XSSFWorkbook(
                new ByteArrayInputStream(all.result().getResponse().getContentAsByteArray()))) {
            assertThat(book.getSheetAt(0).getLastRowNum()).isEqualTo(2);
        }

        Long noor = prospectNamed("Noor Khan").getId();
        String selected = call(get("/api/prospects/export?format=csv&ids=" + noor), admin, null)
                .result().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(selected).contains("Noor Khan").doesNotContain("Asha Rao");

        String csv = call(get("/api/prospects/export?format=csv&company=acme"), admin, null)
                .result().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(csv).contains("'=HYPERLINK(1)").contains(",+91 98765 00101,").doesNotContain("Noor Khan");

        String excluded = call(get("/api/prospects/export?format=csv&excludeIds=" + noor), admin, null)
                .result().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(excluded).doesNotContain("Noor Khan");
    }
}
