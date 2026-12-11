package com.compact.crm.controller;

import com.compact.crm.entity.Employee;
import com.compact.crm.entity.Permission;
import com.compact.crm.entity.Role;
import com.compact.crm.entity.RolePermission;
import com.compact.crm.entity.WhatsAppConsent;
import com.compact.crm.enums.Scope;
import com.compact.crm.enums.WhatsAppConsentStatus;
import com.compact.crm.repository.EmployeeRepository;
import com.compact.crm.repository.PermissionRepository;
import com.compact.crm.repository.RolePermissionRepository;
import com.compact.crm.repository.RoleRepository;
import com.compact.crm.repository.WhatsAppConsentAuditRepository;
import com.compact.crm.repository.WhatsAppConsentRepository;
import com.compact.crm.security.JwtService;
import com.compact.crm.security.UserPrincipal;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * POST /api/whatsapp-consent/lookup over the real security chain (H2). All
 * numbers are made up.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
class WhatsAppConsentLookupApiTest {

    private static final String URL = "/api/whatsapp-consent/lookup";

    private static final String IN = "+919800000001";
    private static final String OUT = "+919800000002";
    private static final String NONE = "+919800000003";
    private static final String NOT_ASKED = "+919800000009";

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtService jwtService;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private RoleRepository roleRepository;
    @Autowired private PermissionRepository permissionRepository;
    @Autowired private RolePermissionRepository rolePermissionRepository;
    @Autowired private WhatsAppConsentRepository consentRepository;
    @Autowired private WhatsAppConsentAuditRepository auditRepository;
    @Autowired private EntityManager entityManager;
    @Autowired private EntityManagerFactory entityManagerFactory;

    private Employee sender;
    private Employee noPermission;

    @BeforeEach
    void setUp() {

        Role senderRole = role("LOOKUP_SENDER");
        grant(senderRole, "WHATSAPP_SEND", Scope.OWN);

        sender = employee("Lookup Sender", "lookup-sender@test.com", "9322222221", senderRole);
        noPermission = employee("Lookup None", "lookup-none@test.com", "9322222222", role("LOOKUP_NONE"));

        consent(IN, WhatsAppConsentStatus.OPTED_IN);
        consent(OUT, WhatsAppConsentStatus.OPTED_OUT);
        consent(NOT_ASKED, WhatsAppConsentStatus.OPTED_IN);
        entityManager.flush();
    }

    // ---------------- authorization ----------------

    @Test
    void needsALogin() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body(IN)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void needsTheWhatsAppSendPermission() throws Exception {
        lookup(noPermission, body(IN))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.results").doesNotExist());
    }

    @Test
    void anAdminAndAnEmployeeHoldingThePermissionAreBothAnswered() throws Exception {

        Role adminRole = role("ADMIN");
        grantIfMissing(adminRole, "WHATSAPP_SEND", Scope.ALL);
        Role employeeRole = role("EMPLOYEE");
        grantIfMissing(employeeRole, "WHATSAPP_SEND", Scope.OWN);

        for (Employee caller : List.of(
                employee("Lookup Admin", "lookup-admin@test.com", "9322222223", adminRole),
                employee("Lookup Staff", "lookup-staff@test.com", "9322222224", employeeRole))) {
            lookup(caller, body(IN))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.results[0].status").value("OPTED_IN"));
        }
    }

    @Test
    void aSenderStillCannotListSearchOrReadTheAuditHistory() throws Exception {

        String bearer = bearer(sender);

        mockMvc.perform(get("/api/whatsapp-consent").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/whatsapp-consent").param("query", "9800000001").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/whatsapp-consent/audit").header("Authorization", bearer))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/whatsapp-consent").header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"OPTED_IN\",\"phone\":\"" + OUT + "\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/whatsapp-consent/bulk-opt-in").header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phones\":[\"" + NONE + "\"],\"source\":\"x\",\"evidence\":\"y\","
                                + "\"consentedAt\":\"2026-01-01\",\"confirmed\":true}"))
                .andExpect(status().isForbidden());
    }

    // ---------------- results ----------------

    @Test
    void reportsOptedInOptedOutAndUnknown() throws Exception {
        lookup(sender, body(IN, OUT, NONE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(3)))
                .andExpect(jsonPath("$.results[0].phone").value(IN))
                .andExpect(jsonPath("$.results[0].status").value("OPTED_IN"))
                .andExpect(jsonPath("$.results[1].phone").value(OUT))
                .andExpect(jsonPath("$.results[1].status").value("OPTED_OUT"))
                .andExpect(jsonPath("$.results[2].phone").value(NONE))
                .andExpect(jsonPath("$.results[2].status").value("UNKNOWN"));
    }

    @Test
    void matchesFormattedNumbersAndCollapsesDuplicates() throws Exception {
        lookup(sender, body(OUT, "+91 98000 00002", "+91-98000-00002", " +91 (98000) 00002 "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(1)))
                .andExpect(jsonPath("$.results[0].phone").value(OUT))
                .andExpect(jsonPath("$.results[0].status").value("OPTED_OUT"));
    }

    @Test
    void neverMatchesAForeignOrLocalFormNumberToAnIndianRecord() throws Exception {

        // The Indian number 916581234567 has an opt-in. A Singapore number
        // +65 8123 4567 sent without "+" has the same 10 digits.
        consent("+916581234567", WhatsAppConsentStatus.OPTED_IN);
        entityManager.flush();

        for (String phone : List.of(
                "6581234567",          // Singapore, "+" missing
                "+6581234567",         // Singapore
                "+447911123456",       // UK
                "+1 415 555 2671",     // US
                "+910987654321",       // not a possible Indian mobile
                "9800000001",          // local form of an opted-in number
                "919800000001")) {     // country code but no "+"
            lookup(sender, body(phone))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.results[0].phone").value(phone))
                    .andExpect(jsonPath("$.results[0].status").value("UNSUPPORTED"));
        }
    }

    @Test
    void textThatIsNotAUsableNumberIsUnsupported_withoutFailingTheOthers() throws Exception {
        lookup(sender, "{\"phones\":[\"abc\",\"+91 98000 00001 / +91 98000 00002\",12345,\"" + IN + "\"]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(4)))
                .andExpect(jsonPath("$.results[?(@.status=='UNSUPPORTED')]", hasSize(3)))
                .andExpect(jsonPath("$.results[?(@.status=='OPTED_IN')].phone").value(IN));
    }

    @Test
    void aBrokenEntryRefusesTheWholeRequest() throws Exception {
        for (String entry : List.of("null", "\"\"", "\"   \"", "\"" + "9".repeat(41) + "\"", "{\"x\":1}", "[]")) {
            lookup(sender, "{\"phones\":[\"" + IN + "\"," + entry + "]}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.results").doesNotExist());
        }
    }

    @Test
    void returnsOnlyTheNumbersAskedAbout_andNoOtherDetail() throws Exception {

        String json = lookup(sender, body(IN)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(json).isEqualTo("{\"results\":[{\"phone\":\"" + IN + "\",\"status\":\"OPTED_IN\"}]}");
    }

    // ---------------- limits ----------------

    @Test
    void anEmptyOrMissingListIsRefused() throws Exception {
        for (String body : List.of("{\"phones\":[]}", "{\"phones\":null}", "{}")) {
            lookup(sender, body).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("Add at least one phone number."));
        }
        lookup(sender, "not json").andExpect(status().isBadRequest());
        lookup(sender, "{\"phones\":\"" + IN + "\"}").andExpect(status().isBadRequest());
    }

    @Test
    void acceptsExactlyTheMaximum() throws Exception {
        lookup(sender, body(numbers(500))).andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(500)));
    }

    @Test
    void refusesMoreThanTheMaximum_withoutPrintingAnyNumber(CapturedOutput output) throws Exception {

        lookup(sender, body(numbers(501))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("At most 500")));

        assertThat(output.getAll()).doesNotContain("9700000").doesNotContain("9800000");
    }

    @Test
    void aSuccessfulLookupLogsACountButNoNumber(CapturedOutput output) throws Exception {

        lookup(sender, body(IN, OUT)).andExpect(status().isOk());

        assertThat(output.getAll())
                .contains("WhatsApp consent lookup by employee " + sender.getId() + ": 2 number(s)")
                .doesNotContain("9800000001").doesNotContain("9800000002");
    }

    // ---------------- read-only, one query ----------------

    @Test
    void changesNothing() throws Exception {

        // read both sides from the database, not from Hibernate's cache
        entityManager.clear();
        long consents = consentRepository.count();
        long audits = auditRepository.count();
        LocalDateTime updated = consentRepository.findByPhoneE164(OUT.substring(1)).orElseThrow().getUpdatedAt();

        lookup(sender, body(IN, OUT, NONE, "+447911123456")).andExpect(status().isOk());
        entityManager.flush();
        entityManager.clear();

        assertThat(consentRepository.count()).isEqualTo(consents);
        assertThat(auditRepository.count()).isEqualTo(audits);
        WhatsAppConsent after = consentRepository.findByPhoneE164(OUT.substring(1)).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(WhatsAppConsentStatus.OPTED_OUT);
        assertThat(after.getUpdatedAt()).isEqualTo(updated);
    }

    @Test
    void runsTheSameNumberOfQueriesForOneNumberAsForMany() throws Exception {

        IntStream.range(0, 50).forEach(i -> consent(numbers(50)[i], WhatsAppConsentStatus.OPTED_IN));
        entityManager.flush();

        long one = statementsFor(body(IN));
        long many = statementsFor(body(numbers(200)));

        assertThat(one).isPositive();
        assertThat(many).isEqualTo(one);
    }

    // ---------------- helpers ----------------

    private long statementsFor(String body) throws Exception {
        String bearer = bearer(sender);
        entityManager.clear();
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        mockMvc.perform(post(URL).header("Authorization", bearer)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
        return statistics.getPrepareStatementCount();
    }

    private ResultActions lookup(Employee caller, String body) throws Exception {
        return mockMvc.perform(post(URL).header("Authorization", bearer(caller))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static String body(String... phones) {
        return java.util.Arrays.stream(phones).map(p -> "\"" + p + "\"")
                .collect(Collectors.joining(",", "{\"phones\":[", "]}"));
    }

    private static String[] numbers(int count) {
        return IntStream.range(0, count).mapToObj(i -> String.format("+9197%08d", i)).toArray(String[]::new);
    }

    private void consent(String phone, WhatsAppConsentStatus status) {
        consentRepository.save(WhatsAppConsent.builder().phoneE164(phone.substring(1)).status(status)
                .source("TEST_SOURCE").evidence("test evidence").consentedAt(LocalDateTime.now()).build());
    }

    private Employee employee(String name, String email, String phone, Role role) {
        return employeeRepository.save(Employee.builder().name(name).email(email).phone(phone)
                .password("x").role(role).build());
    }

    private String bearer(Employee e) {
        return "Bearer " + jwtService.generateToken(new UserPrincipal(e));
    }

    private Role role(String name) {
        return roleRepository.findAll().stream().filter(r -> name.equals(r.getName())).findFirst()
                .orElseGet(() -> roleRepository.save(Role.builder().name(name).rank(10).build()));
    }

    private void grantIfMissing(Role role, String code, Scope scope) {
        boolean granted = rolePermissionRepository.findAll().stream().anyMatch(g ->
                g.getRole().getId().equals(role.getId()) && code.equals(g.getPermission().getCode()));
        if (!granted) {
            grant(role, code, scope);
        }
    }

    private void grant(Role role, String code, Scope scope) {

        Permission p = permissionRepository.findAll().stream().filter(x -> code.equals(x.getCode())).findFirst()
                .orElseGet(() -> permissionRepository.save(Permission.builder().code(code).build()));

        rolePermissionRepository.save(RolePermission.builder().role(role).permission(p).scope(scope).build());
    }
}
