package com.compact.crm.controller;

import com.compact.crm.entity.Lead;
import com.compact.crm.entity.Prospect;
import com.compact.crm.entity.ProspectActivity;
import com.compact.crm.enums.ProspectActivityType;
import com.compact.crm.repository.ProspectActivityRepository;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatcher;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;

// Convert to Lead: prefill, validation, atomicity and "at most one Lead".
class ProspectConversionApiTest extends ProspectTestSupport {

    @MockitoSpyBean private ProspectActivityRepository activitySpy;

    private Long id;

    @BeforeEach
    void importOne() {
        importCsv("First Name,Last Name,Title,Company Name,Email,Work Direct Phone,Mobile Phone,Corporate Phone,"
                + "Person Linkedin Url,Website,City,State,Industry,Why UPS Fits,Account Owner\n"
                + "Asha,Rao,Facility Manager,Acme,asha@acme.test,+91 98765 00101,98765 00102,022 4000 1000,"
                + "https://linkedin.com/in/asha-c,acme.test,Pune,Maharashtra,prospect test industry,Critical lines,Someone\n");
        id = prospectNamed("Asha Rao").getId();
    }

    private String url(String suffix) {
        return "/api/prospects/" + id + suffix;
    }

    // what the completed Lead form submits
    private Map<String, Object> completedForm() {
        Map<String, Object> form = new LinkedHashMap<>();
        form.put("companyName", "Acme");
        form.put("contactPerson", "Asha Rao");
        form.put("designation", "Facility Manager");
        form.put("phone", "9876500101");
        form.put("email", "asha@acme.test");
        form.put("city", "Pune");
        form.put("state", "Maharashtra");
        form.put("industryId", industry.getId());
        form.put("leadSourceId", source.getId());
        form.put("leadStatus", "NEW");
        form.put("assignedEmployeeId", admin.getId());
        form.put("description", "Edited by the admin");
        form.put("products", List.of(Map.of("productId", product.getId(), "quantity", 2)));
        form.put("batteries", List.of());
        return form;
    }

    private void assertNotConverted() {
        Prospect p = prospectRepository.findById(id).orElseThrow();
        assertThat(p.getConvertedAt()).isNull();
        assertThat(leadRepository.count()).isZero();
    }

    @Test
    void theDraftPrefillsWhatIsKnown_andCreatesNothing() {

        JsonNode draft = adminGet(url("/conversion-draft"));

        assertThat(draft.get("alreadyConverted").asBoolean()).isFalse();
        JsonNode d = draft.get("draft");
        assertThat(d.get("companyName").asText()).isEqualTo("Acme");
        assertThat(d.get("contactPerson").asText()).isEqualTo("Asha Rao");
        assertThat(d.get("designation").asText()).isEqualTo("Facility Manager");
        assertThat(d.get("phone").asText()).isEqualTo("9876500101");
        assertThat(d.get("alternatePhone").asText()).isEqualTo("9876500102");
        assertThat(d.get("email").asText()).isEqualTo("asha@acme.test");
        assertThat(d.get("city").asText()).isEqualTo("Pune");
        assertThat(d.get("state").asText()).isEqualTo("Maharashtra");
        assertThat(d.get("industryId").asLong()).isEqualTo(industry.getId());
        // "Apollo" is not in the Lead Source list: left for the admin, not invented
        assertThat(d.get("leadSourceId").isNull()).isTrue();
        assertThat(d.get("pincode").isNull()).isTrue();
        assertThat(d.get("leadStatus").asText()).isEqualTo("NEW");
        assertThat(d.get("assignedEmployeeId").asLong()).isEqualTo(admin.getId());
        assertThat(d.get("description").asText()).contains("Why UPS fits: Critical lines")
                .contains("Company website: acme.test").doesNotContain("4000 1000");

        assertNotConverted();
    }

    @Test
    void theCompanyPhone_isNeverPrefilledAsThePersonsNumber() {

        importCsv(HEADER + "Ravi,Iyer,Buyer,Beta,ravi@beta.test,022 4000 2000,,022 4000 2000,,\n"
                + "Mina,Das,Buyer,Beta,mina@beta.test,,,98765 00999,,\n");

        for (String name : List.of("Ravi Iyer", "Mina Das")) {
            JsonNode draft = adminGet("/api/prospects/" + prospectNamed(name).getId() + "/conversion-draft");
            assertThat(draft.at("/draft/phone").isNull()).as(name).isTrue();
            assertThat(draft.get("notes").toString()).contains("10-digit");
        }
    }

    @Test
    void missingRequiredFields_areRejected_andNothingChanges() {

        for (String field : List.of("companyName", "contactPerson", "designation", "phone", "city", "state",
                "industryId", "leadSourceId", "leadStatus", "assignedEmployeeId", "products")) {
            Map<String, Object> form = completedForm();
            form.remove(field);
            assertThat(adminPost(url("/convert"), form).status()).as(field).isEqualTo(400);
        }

        Map<String, Object> shortPhone = completedForm();
        shortPhone.put("phone", "12345");
        assertThat(adminPost(url("/convert"), shortPhone).status()).isEqualTo(400);

        assertNotConverted();
    }

    @Test
    void submitting_createsExactlyOneLead_withTheEditedValues_andKeepsHistory() {

        ok(adminPost(url("/activities"), Map.of("type", "NOTE", "details", "Before conversion")));

        JsonNode result = ok(adminPost(url("/convert"), completedForm()));

        assertThat(result.get("alreadyConverted").asBoolean()).isFalse();
        Lead lead = leadRepository.findAll().get(0);
        assertThat(leadRepository.count()).isEqualTo(1);
        assertThat(result.get("leadId").asLong()).isEqualTo(lead.getId());
        assertThat(lead.getDescription()).isEqualTo("Edited by the admin");
        assertThat(lead.getContactDeadline()).isNotNull();

        JsonNode detail = adminGet(url(""));
        assertThat(detail.at("/summary/converted").asBoolean()).isTrue();
        assertThat(detail.at("/conversion/leadId").asLong()).isEqualTo(lead.getId());
        assertThat(detail.at("/conversion/convertedByName").asText()).isEqualTo("Prospect Admin");
        assertThat(detail.get("activities").toString()).contains("Before conversion").contains("CONVERSION");
        // the Lead it became is not reported as a suspected duplicate
        assertThat(detail.get("relatedRecords").toString()).doesNotContain("\"LEAD\"");

        assertThat(adminGet("/api/prospects?conversion=CONVERTED").get("totalElements").asInt()).isEqualTo(1);
        assertThat(adminGet("/api/prospects/summary").get("converted").asInt()).isEqualTo(1);
        assertThat(adminGet("/api/prospects/summary").get("conversionRate").asDouble()).isEqualTo(100.0);
        assertThat(followUpRepository.count()).isZero();
    }

    @Test
    void anAdminMayAssignTheLeadToAnyone() {
        Map<String, Object> form = completedForm();
        form.put("assignedEmployeeId", staff.getId());
        ok(adminPost(url("/convert"), form));
        assertThat(leadRepository.findAll()).singleElement()
                .satisfies(l -> assertThat(l.getAssignedEmployee().getId()).isEqualTo(staff.getId()));
    }

    @Test
    void asecondSubmission_returnsTheExistingLead() {

        long first = ok(adminPost(url("/convert"), completedForm())).get("leadId").asLong();

        JsonNode again = ok(adminPost(url("/convert"), completedForm()));
        assertThat(again.get("alreadyConverted").asBoolean()).isTrue();
        assertThat(again.get("leadId").asLong()).isEqualTo(first);

        JsonNode draft = adminGet(url("/conversion-draft"));
        assertThat(draft.get("alreadyConverted").asBoolean()).isTrue();
        assertThat(draft.get("leadId").asLong()).isEqualTo(first);
        assertThat(draft.get("draft").isNull()).isTrue();

        assertThat(leadRepository.count()).isEqualTo(1);
    }

    @Test
    void simultaneousSubmissions_createOnlyOneLead() throws Exception {

        int sessions = 6;
        ExecutorService pool = Executors.newFixedThreadPool(sessions);
        CountDownLatch start = new CountDownLatch(1);

        try {
            List<CompletableFuture<Reply>> running = java.util.stream.IntStream.range(0, sessions)
                    .mapToObj(i -> CompletableFuture.supplyAsync(() -> {
                        try {
                            start.await();
                        } catch (InterruptedException e) {
                            throw new IllegalStateException(e);
                        }
                        return adminPost(url("/convert"), completedForm());
                    }, pool))
                    .toList();
            start.countDown();

            int created = 0;
            java.util.Set<Long> leadIds = new java.util.HashSet<>();
            for (CompletableFuture<Reply> f : running) {
                JsonNode body = ok(f.get(60, TimeUnit.SECONDS));
                leadIds.add(body.get("leadId").asLong());
                if (!body.get("alreadyConverted").asBoolean()) {
                    created++;
                }
            }

            assertThat(created).isEqualTo(1);
            assertThat(leadIds).hasSize(1);
            assertThat(leadRepository.count()).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    // The failure happens AFTER the Lead was created inside the transaction.
    @Test
    void aFailureAfterTheLeadIsCreated_rollsBackBoth() {

        ArgumentMatcher<ProspectActivity> conversionEntry =
                a -> a != null && a.getActivityType() == ProspectActivityType.CONVERSION;
        doThrow(new IllegalStateException("simulated failure")).when(activitySpy).save(argThat(conversionEntry));

        assertThat(adminPost(url("/convert"), completedForm()).status()).isNotEqualTo(200);

        assertNotConverted();
    }

    @Test
    void aFailedLeadCreation_leavesTheProspectUnconverted() {
        Map<String, Object> form = completedForm();
        form.put("industryId", 999999);
        assertThat(adminPost(url("/convert"), form).status()).isEqualTo(404);
        assertNotConverted();
    }

    @Test
    void aConvertedProspect_isReadOnly_exceptForNotes() {

        ok(adminPost(url("/convert"), completedForm()));
        long version = adminGet(url("")).get("version").asLong();

        Reply edit = adminPut(url(""), Map.of("version", version, "outreachStatus", "INTERESTED"));
        assertThat(edit.status()).isEqualTo(409);
        assertThat(edit.body().get("error").asText()).isEqualTo("PROSPECT_CONVERTED");
        assertThat(adminPost(url("/activities"),
                Map.of("type", "OUTREACH", "channel", "PHONE", "details", "x")).status()).isEqualTo(409);
        assertThat(adminPost(url("/activities"),
                Map.of("type", "NOTE", "details", "x", "outreachStatus", "CONTACTED")).status()).isEqualTo(409);
        ok(adminPost(url("/activities"), Map.of("type", "NOTE", "details", "still allowed")));

        JsonNode bulk = ok(adminPost("/api/prospects/bulk-assign",
                Map.of("ids", List.of(id), "assignedEmployeeId", staff.getId())));
        assertThat(bulk.get("skippedIds")).hasSize(1);
    }

    // Deleting the resulting Lead must keep working, and must not reopen conversion.
    @Test
    void deletingTheLead_stillWorks_andTheProspectStaysConverted() {

        long leadId = ok(adminPost(url("/convert"), completedForm())).get("leadId").asLong();

        leadRepository.delete(leadRepository.findById(leadId).orElseThrow());

        JsonNode detail = adminGet(url(""));
        assertThat(detail.at("/summary/converted").asBoolean()).isTrue();
        assertThat(detail.at("/conversion/leadId").isNull()).isTrue();

        JsonNode again = ok(adminPost(url("/convert"), completedForm()));
        assertThat(again.get("alreadyConverted").asBoolean()).isTrue();
        assertThat(again.get("leadId").isNull()).isTrue();
        assertThat(leadRepository.count()).isZero();
    }

    // Deleting an employee who is only a prospect's assignee must keep working.
    @Test
    void deletingAnAssignee_stillWorks() {
        ok(adminPost("/api/prospects/bulk-assign", Map.of("ids", List.of(id), "assignedEmployeeId", manager.getId())));
        activityLogRepository.deleteAll();

        employeeRepository.delete(manager);

        assertThat(adminGet(url("")).at("/summary/assignedEmployeeId").isNull()).isTrue();
    }
}
