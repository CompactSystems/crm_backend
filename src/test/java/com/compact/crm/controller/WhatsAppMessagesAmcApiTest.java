package com.compact.crm.controller;

import com.compact.crm.entity.Employee;
import com.compact.crm.entity.Industry;
import com.compact.crm.entity.Lead;
import com.compact.crm.entity.LeadSourceMaster;
import com.compact.crm.entity.Opportunity;
import com.compact.crm.entity.OpportunityProduct;
import com.compact.crm.entity.Permission;
import com.compact.crm.entity.Product;
import com.compact.crm.entity.Role;
import com.compact.crm.entity.RolePermission;
import com.compact.crm.enums.LeadStatus;
import com.compact.crm.enums.LeadValidity;
import com.compact.crm.enums.Scope;
import com.compact.crm.repository.EmployeeRepository;
import com.compact.crm.repository.IndustryRepository;
import com.compact.crm.repository.LeadRepository;
import com.compact.crm.repository.LeadSourceMasterRepository;
import com.compact.crm.repository.OpportunityRepository;
import com.compact.crm.repository.PermissionRepository;
import com.compact.crm.repository.ProductRepository;
import com.compact.crm.repository.RolePermissionRepository;
import com.compact.crm.repository.RoleRepository;
import com.compact.crm.security.JwtService;
import com.compact.crm.security.UserPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import com.compact.crm.service.AmcOpportunityService;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * GET /api/whatsapp-messages/amc-opportunities and its lookup: the AMC
 * Opportunities (those assigned to the configured source employee) for the
 * WhatsApp Messages page. Read-only; WHATSAPP_SEND required; only the source
 * employee's Opportunities are ever returned, whoever asks.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = {
        "crm.amc.source-employee-name=hyd amc - support",
        "crm.whatsapp.survey-url=https://forms.gle/ExampleOnly1"
})
class WhatsAppMessagesAmcApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtService jwtService;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private RoleRepository roleRepository;
    @Autowired private PermissionRepository permissionRepository;
    @Autowired private RolePermissionRepository rolePermissionRepository;
    @Autowired private IndustryRepository industryRepository;
    @Autowired private LeadSourceMasterRepository leadSourceMasterRepository;
    @Autowired private LeadRepository leadRepository;
    @Autowired private OpportunityRepository opportunityRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private AmcOpportunityService amcService;

    private Employee amcSupport;
    private Employee otherOwner;
    private String senderToken;     // EMPLOYEE role, WHATSAPP_SEND, OWN scope
    private String noSendToken;     // no WHATSAPP_SEND
    private Industry industry;
    private LeadSourceMaster leadSource;
    private Opportunity amcOne;
    private Opportunity amcTwo;
    private Opportunity notAmc;

    @BeforeEach
    void setUp() {

        Role senderRole = role("AMC_SENDER_TEST", 10);
        Role plainRole = role("AMC_PLAIN_TEST", 9);

        grant(senderRole, "WHATSAPP_SEND");
        grant(senderRole, "OPPORTUNITY_VIEW"); // OWN scope: must NOT be what lets them see AMC records

        amcSupport = employee("hyd amc - support", "amc-support@test.com", "9320000001", plainRole);
        otherOwner = employee("Someone Else", "amc-other@test.com", "9320000002", plainRole);
        senderToken = token(employee("Sender", "amc-sender@test.com", "9320000003", senderRole));
        noSendToken = token(employee("No Send", "amc-nosend@test.com", "9320000004", plainRole));

        industry = industryRepository.save(Industry.builder().name("AMC Industry").build());
        leadSource = leadSourceMasterRepository.save(LeadSourceMaster.builder().name("AMC Source").build());

        Product ups = productRepository.save(Product.builder().name("Online UPS 10kVA").isActive(true).build());
        Product stab = productRepository.save(Product.builder().name("Servo Stabilizer").isActive(true).build());

        amcOne = opportunity(amcSupport, "AMC - Acme Pharma", "Acme Pharma Pvt Ltd", "Ravi Kumar", "9876543210",
                LocalDate.of(2026, 4, 1), LocalDate.of(2027, 3, 31), ups, stab);
        amcTwo = opportunity(amcSupport, "AMC - Beta Foods", "Beta Foods", "Sunita", "9876500000",
                null, null, ups);
        notAmc = opportunity(otherOwner, "Sale - Gamma Steel", "Gamma Steel", "Gopal", "9811111111",
                null, null, ups);
    }

    // ------------------------------------------------------------ list

    @Test
    void list_returnsOnlyTheSourceEmployeesOpportunities_withMappedFields() throws Exception {

        mockMvc.perform(get("/api/whatsapp-messages/amc-opportunities").header("Authorization", senderToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sourceAvailable").value(true))
                .andExpect(jsonPath("$.sourceName").value("hyd amc - support"))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[?(@.id==" + amcOne.getId() + ")].companyName").value("Acme Pharma Pvt Ltd"))
                .andExpect(jsonPath("$.content[?(@.id==" + amcOne.getId() + ")].contactName").value("Ravi Kumar"))
                .andExpect(jsonPath("$.content[?(@.id==" + amcOne.getId() + ")].contactPhone").value("9876543210"))
                .andExpect(jsonPath("$.content[?(@.id==" + amcOne.getId() + ")].amcFrom").value("2026-04-01"))
                .andExpect(jsonPath("$.content[?(@.id==" + amcOne.getId() + ")].amcTo").value("2027-03-31"))
                .andExpect(jsonPath("$.content[?(@.id==" + amcOne.getId() + ")].products[*]").value(
                        org.hamcrest.Matchers.hasItems("Online UPS 10kVA", "Servo Stabilizer")))
                .andExpect(jsonPath("$.content[?(@.id==" + notAmc.getId() + ")]").isEmpty());
    }

    @Test
    void list_missingAmcData_isReturnedAsNull_notInvented() throws Exception {

        mockMvc.perform(get("/api/whatsapp-messages/amc-opportunities").param("search", "beta")
                        .header("Authorization", senderToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(amcTwo.getId()))
                .andExpect(jsonPath("$.content[0].amcFrom").doesNotExist())
                .andExpect(jsonPath("$.content[0].amcTo").doesNotExist());
    }

    @Test
    void list_searchesCompanyContactPhoneAndProduct() throws Exception {

        for (String term : new String[]{"acme", "ravi", "98765432", "servo stab"}) {
            mockMvc.perform(get("/api/whatsapp-messages/amc-opportunities").param("search", term)
                            .header("Authorization", senderToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(1))
                    .andExpect(jsonPath("$.content[0].id").value(amcOne.getId()));
        }
    }

    @Test
    void list_phoneSearchIgnoresSpacesAndPunctuation() throws Exception {

        amcOne.setContactPhone("+91 98765-43210");
        opportunityRepository.saveAndFlush(amcOne);

        for (String term : new String[]{"98765 43210", "9876543210", "(91) 98765", "+91 98765-43"}) {
            mockMvc.perform(get("/api/whatsapp-messages/amc-opportunities").param("search", term)
                            .header("Authorization", senderToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content[0].id").value(amcOne.getId()));
        }
    }

    @Test
    void list_search_doesNotReachOtherEmployeesOpportunities() throws Exception {

        mockMvc.perform(get("/api/whatsapp-messages/amc-opportunities").param("search", "gamma")
                        .header("Authorization", senderToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.content").isEmpty());
    }

    @Test
    void list_searchWildcardsAreLiteral() throws Exception {

        mockMvc.perform(get("/api/whatsapp-messages/amc-opportunities").param("search", "%")
                        .header("Authorization", senderToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void list_requiresWhatsAppSend_andAuthentication() throws Exception {

        mockMvc.perform(get("/api/whatsapp-messages/amc-opportunities").header("Authorization", noSendToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/whatsapp-messages/amc-opportunities"))
                .andExpect(status().is4xxClientError());
    }

    @Test
    void list_whenTheSourceEmployeeDoesNotExist_saysSo_andReturnsNothing() throws Exception {

        amcOne.setAssignedEmployee(otherOwner);
        amcTwo.setAssignedEmployee(otherOwner);
        opportunityRepository.saveAll(java.util.List.of(amcOne, amcTwo));
        amcSupport.setName("Renamed Person");
        employeeRepository.saveAndFlush(amcSupport);

        mockMvc.perform(get("/api/whatsapp-messages/amc-opportunities").header("Authorization", senderToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sourceAvailable").value(false))
                .andExpect(jsonPath("$.sourceMessage").value(
                        org.hamcrest.Matchers.containsString("No employee named \"hyd amc - support\"")))
                .andExpect(jsonPath("$.content").isEmpty());
    }

    @Test
    void list_whenTheNameMatchesTwoEmployees_refusesToGuess() throws Exception {

        employee("  HYD   AMC - Support ", "amc-dup@test.com", "9320000009", role("AMC_PLAIN_TEST", 9));

        mockMvc.perform(get("/api/whatsapp-messages/amc-opportunities").header("Authorization", senderToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sourceAvailable").value(false))
                .andExpect(jsonPath("$.sourceMessage").value(
                        org.hamcrest.Matchers.containsString("More than one employee")))
                .andExpect(jsonPath("$.content").isEmpty());
    }

    @Test
    void list_findsTheSourceEmployeeWhateverTheCaseAndSpacing() throws Exception {

        amcSupport.setName("  HYD   AMC - Support  ");
        employeeRepository.saveAndFlush(amcSupport);

        mockMvc.perform(get("/api/whatsapp-messages/amc-opportunities").header("Authorization", senderToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sourceAvailable").value(true))
                .andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test
    void list_doesNotMatchAnUnrelatedSimilarName() throws Exception {

        amcSupport.setName("Hyd AMC Support"); // no dash: a different name
        employeeRepository.saveAndFlush(amcSupport);

        mockMvc.perform(get("/api/whatsapp-messages/amc-opportunities").header("Authorization", senderToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sourceAvailable").value(false))
                .andExpect(jsonPath("$.content").isEmpty());
    }

    @Test
    void list_sourceFoundButNothingAssigned_isAnEmptyListNotAnError() throws Exception {

        amcOne.setAssignedEmployee(otherOwner);
        amcTwo.setAssignedEmployee(otherOwner);
        opportunityRepository.saveAllAndFlush(java.util.List.of(amcOne, amcTwo));

        mockMvc.perform(get("/api/whatsapp-messages/amc-opportunities").header("Authorization", senderToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sourceAvailable").value(true))
                .andExpect(jsonPath("$.sourceName").value("hyd amc - support"))
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.content").isEmpty());
    }

    @Test
    void list_explicitEmployeeId_overridesTheName() throws Exception {

        Object target = AopTestUtils.getUltimateTargetObject(amcService);
        String before = (String) ReflectionTestUtils.getField(target, "sourceId");

        try {
            // the name still matches amcSupport, but the id points at someone else
            ReflectionTestUtils.setField(target, "sourceId", String.valueOf(otherOwner.getId()));

            mockMvc.perform(get("/api/whatsapp-messages/amc-opportunities").header("Authorization", senderToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.sourceAvailable").value(true))
                    .andExpect(jsonPath("$.sourceName").value("Someone Else"))
                    .andExpect(jsonPath("$.totalElements").value(1))
                    .andExpect(jsonPath("$.content[0].id").value(notAmc.getId()));

            ReflectionTestUtils.setField(target, "sourceId", "999999");

            mockMvc.perform(get("/api/whatsapp-messages/amc-opportunities").header("Authorization", senderToken))
                    .andExpect(jsonPath("$.sourceAvailable").value(false))
                    .andExpect(jsonPath("$.sourceMessage").value(
                            org.hamcrest.Matchers.containsString("id does not exist")));

            ReflectionTestUtils.setField(target, "sourceId", "abc");

            mockMvc.perform(get("/api/whatsapp-messages/amc-opportunities").header("Authorization", senderToken))
                    .andExpect(jsonPath("$.sourceAvailable").value(false))
                    .andExpect(jsonPath("$.sourceMessage").value(
                            org.hamcrest.Matchers.containsString("not a number")));
        } finally {
            ReflectionTestUtils.setField(target, "sourceId", before);
        }
    }

    @Test
    void list_pagesLargeResults() throws Exception {

        for (int i = 0; i < 30; i++) {
            opportunity(amcSupport, "Bulk AMC " + i, "Bulk Co " + i, "Bulk Person", "9876500" + (100 + i),
                    null, null);
        }

        mockMvc.perform(get("/api/whatsapp-messages/amc-opportunities").param("size", "10").param("page", "2")
                        .header("Authorization", senderToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(10))
                .andExpect(jsonPath("$.totalElements").value(32))
                .andExpect(jsonPath("$.totalPages").value(4));
    }

    // ------------------------------------------------------------ lookup

    @Test
    void lookup_returnsChosenRecords_andReportsOutOfScopeOnesAsMissing() throws Exception {

        String body = "{\"ids\":[" + amcOne.getId() + "," + notAmc.getId() + ",999999]}";

        mockMvc.perform(post("/api/whatsapp-messages/amc-opportunities/lookup")
                        .header("Authorization", senderToken).contentType("application/json").content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(amcOne.getId()))
                .andExpect(jsonPath("$.missingIds.length()").value(2))
                .andExpect(jsonPath("$.missingIds[0]").value(notAmc.getId()))
                .andExpect(jsonPath("$.missingIds[1]").value(999999));
    }

    @Test
    void lookup_validatesTheRequest_andRequiresWhatsAppSend() throws Exception {

        mockMvc.perform(post("/api/whatsapp-messages/amc-opportunities/lookup")
                        .header("Authorization", senderToken).contentType("application/json").content("{\"ids\":[]}"))
                .andExpect(status().isBadRequest());

        ArrayList<Long> tooMany = new ArrayList<>();
        for (long i = 1; i <= 201; i++) tooMany.add(i);

        mockMvc.perform(post("/api/whatsapp-messages/amc-opportunities/lookup")
                        .header("Authorization", senderToken).contentType("application/json")
                        .content("{\"ids\":" + tooMany + "}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/whatsapp-messages/amc-opportunities/lookup")
                        .header("Authorization", noSendToken).contentType("application/json")
                        .content("{\"ids\":[" + amcOne.getId() + "]}"))
                .andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------ config

    @Test
    void config_returnsTheConfiguredSurveyLink_toSenders_only() throws Exception {

        mockMvc.perform(get("/api/whatsapp-messages/config").header("Authorization", senderToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.surveyUrl").value("https://forms.gle/ExampleOnly1"))
                .andExpect(jsonPath("$.surveyUrlProblem").doesNotExist())
                .andExpect(jsonPath("$.amcSourceName").value("hyd amc - support"));

        mockMvc.perform(get("/api/whatsapp-messages/config").header("Authorization", noSendToken))
                .andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------ helpers

    private Role role(String name, int rank) {
        return roleRepository.findAll().stream().filter(r -> name.equals(r.getName())).findFirst()
                .orElseGet(() -> roleRepository.save(Role.builder().name(name).rank(rank).build()));
    }

    private void grant(Role role, String code) {

        Permission p = permissionRepository.findAll().stream().filter(x -> code.equals(x.getCode())).findFirst()
                .orElseGet(() -> permissionRepository.save(Permission.builder().code(code).build()));

        rolePermissionRepository.save(RolePermission.builder().role(role).permission(p).scope(Scope.OWN).build());
    }

    private Employee employee(String name, String email, String phone, Role role) {
        return employeeRepository.save(Employee.builder()
                .name(name).email(email).phone(phone).password("x").role(role).build());
    }

    private String token(Employee e) {
        return "Bearer " + jwtService.generateToken(new UserPrincipal(e));
    }

    private Opportunity opportunity(Employee owner, String title, String company, String contact, String phone,
                                    LocalDate amcFrom, LocalDate amcTo, Product... products) {

        Lead lead = leadRepository.save(Lead.builder()
                .companyName(company).contactPerson("Lead contact").phone("1112223334")
                .city("Hyderabad").state("TS").industry(industry).leadSource(leadSource)
                .leadStatus(LeadStatus.VALID).leadValidity(LeadValidity.VALID)
                .amcFromDate(amcFrom == null ? null : amcFrom.minusYears(5))
                .amcToDate(amcTo == null ? null : amcTo.minusYears(5)).assignedEmployee(owner).build());

        Opportunity o = Opportunity.builder()
                .title(title).lead(lead).assignedEmployee(owner)
                .contactPerson(contact).contactPhone(phone)
                // reminders read the Opportunity's own dates; the Lead's differ on purpose
                .amcFromDate(amcFrom).amcToDate(amcTo).build();

        for (Product p : products) {
            o.getOpportunityProducts().add(OpportunityProduct.builder().opportunity(o).product(p).quantity(1).build());
        }

        return opportunityRepository.saveAndFlush(o);
    }
}
