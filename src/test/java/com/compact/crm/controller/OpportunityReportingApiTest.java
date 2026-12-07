package com.compact.crm.controller;

import com.compact.crm.entity.ActivityType;
import com.compact.crm.entity.Battery;
import com.compact.crm.entity.Customer;
import com.compact.crm.entity.Employee;
import com.compact.crm.entity.FollowUp;
import com.compact.crm.entity.Industry;
import com.compact.crm.entity.Lead;
import com.compact.crm.entity.LeadBattery;
import com.compact.crm.entity.LeadProduct;
import com.compact.crm.entity.LeadSourceMaster;
import com.compact.crm.entity.Opportunity;
import com.compact.crm.entity.OpportunityBattery;
import com.compact.crm.entity.OpportunityProduct;
import com.compact.crm.entity.Permission;
import com.compact.crm.entity.Product;
import com.compact.crm.entity.Role;
import com.compact.crm.entity.RolePermission;
import com.compact.crm.entity.SalesStage;
import com.compact.crm.enums.FollowUpStatus;
import com.compact.crm.enums.LeadStatus;
import com.compact.crm.enums.LeadValidity;
import com.compact.crm.enums.SalesStageType;
import com.compact.crm.enums.Scope;
import com.compact.crm.repository.ActivityTypeRepository;
import com.compact.crm.repository.BatteryRepository;
import com.compact.crm.repository.CustomerRepository;
import com.compact.crm.repository.EmployeeRepository;
import com.compact.crm.repository.FollowUpRepository;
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
import com.compact.crm.service.SalesStageService;
import com.compact.crm.util.BusinessClock;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end over HTTP (real security chain, JSON binding, controllers, H2):
 * mandatory Product/Battery on new Leads, Lead -> Opportunity conversion
 * carrying Product AND Battery (the missing-Battery regression), editing the
 * Opportunity's own contact / product / battery / closing date without
 * touching the Lead, exports whose columns follow the column chooser and
 * reflect those edits, the In Progress export matching its list, multi-value
 * filters (OR within a filter, AND across filters), "all matching minus
 * unticked" exports beyond one 100-row page, and RBAC scope on all of it.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class OpportunityReportingApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtService jwtService;
    @Autowired private EntityManager entityManager;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private RoleRepository roleRepository;
    @Autowired private PermissionRepository permissionRepository;
    @Autowired private RolePermissionRepository rolePermissionRepository;
    @Autowired private IndustryRepository industryRepository;
    @Autowired private LeadSourceMasterRepository leadSourceMasterRepository;
    @Autowired private LeadRepository leadRepository;
    @Autowired private OpportunityRepository opportunityRepository;
    @Autowired private CustomerRepository customerRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private BatteryRepository batteryRepository;
    @Autowired private FollowUpRepository followUpRepository;
    @Autowired private ActivityTypeRepository activityTypeRepository;
    @Autowired private SalesStageService salesStageService;

    private static final List<String> ALL_PERMISSIONS = List.of(
            "LEAD_VIEW", "LEAD_MANAGE", "LEAD_EXPORT",
            "OPPORTUNITY_VIEW", "OPPORTUNITY_MANAGE", "OPPORTUNITY_EXPORT",
            "CUSTOMER_VIEW", "CUSTOMER_EXPORT", "FOLLOWUP_VIEW", "FOLLOWUP_MANAGE", "FOLLOWUP_EXPORT", "ACTIVITY_VIEW");

    private Employee admin;
    private Employee staffA;
    private Employee staffB;
    private String adminToken;
    private String staffBToken;

    private Industry industry;
    private LeadSourceMaster leadSource;
    private Product productA;
    private Product productB;
    private Battery batteryA;
    private Battery batteryB;
    private ActivityType activityType;

    private SalesStage inProgress;
    private SalesStage won;

    @BeforeEach
    void setUp() {

        Role adminRole = role("ADMIN", 100);
        Role employeeRole = role("EMPLOYEE", 10);

        for (String code : ALL_PERMISSIONS) {
            grant(adminRole, code, Scope.ALL);
            grant(employeeRole, code, Scope.OWN);
        }

        admin = employee("Report Admin", "report-admin@test.com", "9300000001", adminRole);
        staffA = employee("Staff A", "staff-a@test.com", "9300000002", employeeRole);
        staffB = employee("Staff B", "staff-b@test.com", "9300000003", employeeRole);

        adminToken = "Bearer " + jwtService.generateToken(new UserPrincipal(admin));
        staffBToken = "Bearer " + jwtService.generateToken(new UserPrincipal(staffB));

        industry = industryRepository.save(Industry.builder().name("Report Industry").build());
        leadSource = leadSourceMasterRepository.save(LeadSourceMaster.builder().name("Report Source").build());
        productA = productRepository.save(Product.builder().name("Online UPS 10kVA").build());
        productB = productRepository.save(Product.builder().name("Inverter 5kVA").build());
        batteryA = batteryRepository.save(Battery.builder().name("SMF 12V 42Ah").build());
        batteryB = batteryRepository.save(Battery.builder().name("Lithium 48V").build());
        activityType = activityTypeRepository.save(ActivityType.builder().name("Report Call").build());

        inProgress = salesStageService.getByType(SalesStageType.IN_PROGRESS);
        won = salesStageService.getByType(SalesStageType.WON);
    }

    // ---------------------------------------------------------------- helpers

    private Role role(String name, int rank) {
        return roleRepository.findAll().stream()
                .filter(r -> name.equals(r.getName())).findFirst()
                .orElseGet(() -> roleRepository.save(Role.builder().name(name).rank(rank).build()));
    }

    private void grant(Role role, String code, Scope scope) {

        Permission p = permissionRepository.findAll().stream()
                .filter(x -> code.equals(x.getCode())).findFirst()
                .orElseGet(() -> permissionRepository.save(Permission.builder().code(code).build()));

        rolePermissionRepository.findAll().stream()
                .filter(rp -> rp.getRole().getId().equals(role.getId()) && rp.getPermission().getId().equals(p.getId()))
                .findFirst()
                .ifPresentOrElse(
                        rp -> {
                            rp.setScope(scope);
                            rolePermissionRepository.save(rp);
                        },
                        () -> rolePermissionRepository.save(
                                RolePermission.builder().role(role).permission(p).scope(scope).build()));
    }

    private Employee employee(String name, String email, String phone, Role role) {
        return employeeRepository.save(Employee.builder()
                .name(name).email(email).phone(phone).password("x").role(role).build());
    }

    // A VALID lead (ready to convert) with the given line items and a
    // qualifying next action, stored directly.
    private Lead storedLead(String company, Employee owner, Product product, Battery battery) {

        Lead lead = Lead.builder()
                .companyName(company).contactPerson("Ravi Kumar").designation("Manager")
                .phone("9812345678").email("ravi@" + company.toLowerCase().replace(" ", "") + ".test")
                .city("Pune").state("MH").industry(industry).leadSource(leadSource)
                .leadStatus(LeadStatus.VALID).leadValidity(LeadValidity.VALID)
                .assignedEmployee(owner).build();

        if (product != null) {
            lead.getLeadProducts().add(LeadProduct.builder().lead(lead).product(product).quantity(2).build());
        }

        if (battery != null) {
            lead.getLeadBatteries().add(LeadBattery.builder().lead(lead).battery(battery).quantity(4).build());
        }

        lead = leadRepository.save(lead);

        followUpRepository.save(FollowUp.builder()
                .lead(lead).employee(owner).activityType(activityType)
                .status(FollowUpStatus.PENDING)
                .scheduledDate(java.time.LocalDateTime.now().plusDays(7))
                .remarks("Call to discuss the quotation").build());

        return lead;
    }

    // An Opportunity stored directly (bulk data for the list/export tests).
    private Opportunity storedOpportunity(String title, Employee owner, SalesStage stage, Product product, Battery battery) {

        Lead lead = leadRepository.save(Lead.builder()
                .companyName(title + " Co").contactPerson("C").phone("9000000000")
                .city("Pune").state("MH").industry(industry).leadSource(leadSource)
                .leadStatus(LeadStatus.VALID).leadValidity(LeadValidity.VALID)
                .assignedEmployee(owner).build());

        Opportunity o = Opportunity.builder()
                .title(title).lead(lead).salesStage(stage).leadValidity(LeadValidity.VALID)
                .expectedClosingDate(BusinessClock.today().plusDays(30))
                .contactPerson("C").contactPhone("9000000000").build();

        o.getOpportunityProducts().add(OpportunityProduct.builder().opportunity(o).product(product).quantity(1).build());
        o.getOpportunityBatteries().add(OpportunityBattery.builder().opportunity(o).battery(battery).quantity(1).build());

        return opportunityRepository.save(o);
    }

    private Map<String, Object> leadBody(String company, Long productId, Long batteryId) {

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("companyName", company);
        body.put("contactPerson", "Meera");
        body.put("designation", "Buyer");
        body.put("phone", "9876501234");
        body.put("city", "Pune");
        body.put("state", "MH");
        body.put("industryId", industry.getId());
        body.put("leadSourceId", leadSource.getId());
        body.put("leadStatus", "NEW");
        body.put("assignedEmployeeId", admin.getId());

        if (productId != null) {
            body.put("products", List.of(Map.of("productId", productId, "quantity", 1)));
        }

        if (batteryId != null) {
            body.put("batteries", List.of(Map.of("batteryId", batteryId, "quantity", 1)));
        }

        return body;
    }

    private Map<String, Object> opportunityBody(String stage, String closingDate) {

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("title", "UPS for plant");
        body.put("productValue", 250000);
        body.put("expectedClosingDate", closingDate);
        body.put("salesStage", stage);
        body.put("leadValidity", "VALID");
        return body;
    }

    private String json(Object body) throws Exception {
        return objectMapper.writeValueAsString(body);
    }

    private JsonNode read(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private MvcResult perform(MockHttpServletRequestBuilder request, String token, int expectedStatus) throws Exception {
        return mockMvc.perform(request.header("Authorization", token))
                .andExpect(status().is(expectedStatus))
                .andReturn();
    }

    // CSV export -> rows (header first), BOM stripped.
    private List<List<String>> csv(MvcResult result) {

        String text = new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8)
                .replace("﻿", "");

        List<List<String>> rows = new ArrayList<>();

        for (String line : text.split("\\r?\\n")) {
            if (!line.isEmpty()) {
                rows.add(Arrays.stream(line.split(",", -1))
                        .map(c -> c.startsWith("\"") && c.endsWith("\"") ? c.substring(1, c.length() - 1) : c)
                        .toList());
            }
        }

        return rows;
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }

    // ---------------------------------------------------------- Lead create

    @Test
    void creatingALead_requiresAProduct_butBatteryIsOptional() throws Exception {

        mockMvc.perform(post("/api/leads").header("Authorization", adminToken).contentType("application/json")
                        .content(json(leadBody("No Product Ltd", null, batteryA.getId()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Please select at least one Product."));

        // an unfilled row does not count as a product
        Map<String, Object> blankRow = leadBody("Blank Row Ltd", null, batteryA.getId());
        blankRow.put("products", List.of());
        mockMvc.perform(post("/api/leads").header("Authorization", adminToken).contentType("application/json")
                        .content(json(blankRow)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Please select at least one Product."));

        assertThat(leadRepository.findAll()).noneMatch(l -> l.getCompanyName().endsWith(" Ltd"));

        mockMvc.perform(post("/api/leads").header("Authorization", adminToken).contentType("application/json")
                        .content(json(leadBody("Complete Ltd", productA.getId(), batteryA.getId()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.leadProducts[0].product.name").value("Online UPS 10kVA"))
                .andExpect(jsonPath("$.leadBatteries[0].battery.name").value("SMF 12V 42Ah"));

        // a Product and no Battery: created, with no battery - batteries omitted or an empty list
        mockMvc.perform(post("/api/leads").header("Authorization", adminToken).contentType("application/json")
                        .content(json(leadBody("Product Only Ltd", productA.getId(), null))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.leadProducts[0].product.name").value("Online UPS 10kVA"))
                .andExpect(jsonPath("$.leadBatteries").isEmpty());

        Map<String, Object> emptyBatteries = leadBody("Empty Batteries Ltd", productA.getId(), null);
        emptyBatteries.put("batteries", List.of());
        mockMvc.perform(post("/api/leads").header("Authorization", adminToken).contentType("application/json")
                        .content(json(emptyBatteries)))
                .andExpect(status().isOk());

        Lead productOnly = leadRepository.findAll().stream()
                .filter(l -> l.getCompanyName().equals("Product Only Ltd")).findFirst().orElseThrow();
        assertThat(productOnly.getLeadBatteries()).isEmpty();
        assertThat(productOnly.getLeadProducts()).hasSize(1);
    }

    @Test
    void anOlderLeadWithoutProductOrBattery_canStillBeEdited_butALeadCannotLoseItsProduct() throws Exception {

        // historical lead: no product, no battery
        Lead legacy = leadRepository.save(Lead.builder()
                .companyName("Legacy Co").contactPerson("Old").designation("M").phone("9811111111")
                .city("Pune").state("MH").industry(industry).leadSource(leadSource)
                .leadStatus(LeadStatus.NEW).leadValidity(LeadValidity.VALID).assignedEmployee(admin).build());

        Map<String, Object> edit = leadBody("Legacy Co", null, null);
        edit.put("city", "Mumbai");

        mockMvc.perform(put("/api/leads/" + legacy.getId()).header("Authorization", adminToken)
                        .contentType("application/json").content(json(edit)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.city").value("Mumbai"));

        // a lead that has them cannot drop them in an edit
        MvcResult created = perform(post("/api/leads").contentType("application/json")
                .content(json(leadBody("Keeps Items", productA.getId(), batteryA.getId()))), adminToken, 200);
        long id = read(created).get("id").asLong();

        mockMvc.perform(put("/api/leads/" + id).header("Authorization", adminToken)
                        .contentType("application/json").content(json(leadBody("Keeps Items", null, batteryA.getId()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Please select at least one Product."));

        // Battery is optional: its last one can be removed
        mockMvc.perform(put("/api/leads/" + id).header("Authorization", adminToken)
                        .contentType("application/json").content(json(leadBody("Keeps Items", productA.getId(), null))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.leadBatteries").isEmpty());
    }

    // ------------------------------------------ conversion and Opportunity edit

    @Test
    void conversion_carriesProductAndBattery_andTheOpportunityIsThenEditedOnItsOwn() throws Exception {

        String closing = BusinessClock.today().plusDays(30).toString();
        Lead lead = storedLead("Sunrise Foods", admin, productA, batteryA);

        // Convert: Product AND Battery (the regression) plus contact are copied.
        MvcResult converted = mockMvc.perform(post("/api/opportunities/convert/" + lead.getId())
                        .header("Authorization", adminToken).contentType("application/json")
                        .content(json(opportunityBody("IN PROGRESS", closing))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.opportunityProducts[0].product.name").value("Online UPS 10kVA"))
                .andExpect(jsonPath("$.opportunityProducts[0].quantity").value(2))
                .andExpect(jsonPath("$.opportunityBatteries[0].battery.name").value("SMF 12V 42Ah"))
                .andExpect(jsonPath("$.opportunityBatteries[0].quantity").value(4))
                .andExpect(jsonPath("$.contactPerson").value("Ravi Kumar"))
                .andExpect(jsonPath("$.contactPhone").value("9812345678"))
                .andExpect(jsonPath("$.contactEmail").value("ravi@sunrisefoods.test"))
                .andReturn();

        long id = read(converted).get("id").asLong();

        // Persisted, not just echoed back.
        flushAndClear();
        Opportunity stored = opportunityRepository.findById(id).orElseThrow();
        assertThat(stored.getOpportunityBatteries()).extracting(b -> b.getBattery().getName()).containsExactly("SMF 12V 42Ah");
        assertThat(stored.getOpportunityProducts()).extracting(p -> p.getProduct().getName()).containsExactly("Online UPS 10kVA");

        mockMvc.perform(get("/api/opportunities/" + id).header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.opportunityBatteries[0].battery.name").value("SMF 12V 42Ah"));

        // The requirement changes: new contact, Product B x3, Battery B x1, later closing date.
        String newClosing = BusinessClock.today().plusDays(60).toString();
        Map<String, Object> edit = opportunityBody("IN PROGRESS", newClosing);
        edit.put("closingDateChangeReason", "Customer moved budget approval");
        edit.put("contactPerson", "Anita Desai");
        edit.put("contactPhone", "9000011111");
        edit.put("contactEmail", "anita@sunrisefoods.test");
        edit.put("products", List.of(Map.of("productId", productB.getId(), "quantity", 3)));
        edit.put("batteries", List.of(Map.of("batteryId", batteryB.getId(), "quantity", 1)));

        mockMvc.perform(put("/api/opportunities/" + id).header("Authorization", adminToken)
                        .contentType("application/json").content(json(edit)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contactPerson").value("Anita Desai"))
                .andExpect(jsonPath("$.opportunityProducts.length()").value(1))
                .andExpect(jsonPath("$.opportunityProducts[0].product.name").value("Inverter 5kVA"))
                .andExpect(jsonPath("$.opportunityBatteries[0].battery.name").value("Lithium 48V"));

        // Re-read from the database.
        flushAndClear();
        mockMvc.perform(get("/api/opportunities/" + id).header("Authorization", adminToken))
                .andExpect(jsonPath("$.contactPerson").value("Anita Desai"))
                .andExpect(jsonPath("$.contactPhone").value("9000011111"))
                .andExpect(jsonPath("$.contactEmail").value("anita@sunrisefoods.test"))
                .andExpect(jsonPath("$.expectedClosingDate").value(newClosing))
                .andExpect(jsonPath("$.opportunityProducts[0].product.name").value("Inverter 5kVA"))
                .andExpect(jsonPath("$.opportunityProducts[0].quantity").value(3))
                .andExpect(jsonPath("$.opportunityBatteries[0].battery.name").value("Lithium 48V"));

        // The Lead keeps its original values (traceability) and stays linked.
        Lead reloadedLead = leadRepository.findById(lead.getId()).orElseThrow();
        assertThat(reloadedLead.getContactPerson()).isEqualTo("Ravi Kumar");
        assertThat(reloadedLead.getLeadProducts()).extracting(p -> p.getProduct().getName()).containsExactly("Online UPS 10kVA");
        assertThat(reloadedLead.getLeadBatteries()).extracting(b -> b.getBattery().getName()).containsExactly("SMF 12V 42Ah");
        assertThat(opportunityRepository.findById(id).orElseThrow().getLead().getId()).isEqualTo(lead.getId());

        // A later save that does not send the details (older client / other
        // fields only) does NOT reset them to the Lead's values.
        Map<String, Object> titleOnly = opportunityBody("IN PROGRESS", newClosing);
        titleOnly.put("title", "UPS for plant - phase 2");
        mockMvc.perform(put("/api/opportunities/" + id).header("Authorization", adminToken)
                        .contentType("application/json").content(json(titleOnly)))
                .andExpect(status().isOk());

        // Editing the Lead afterwards does not change the Opportunity either.
        Map<String, Object> leadEdit = leadBody("Sunrise Foods", productA.getId(), batteryA.getId());
        leadEdit.put("leadStatus", "VALID");
        leadEdit.put("contactPerson", "Someone Else");
        mockMvc.perform(put("/api/leads/" + lead.getId()).header("Authorization", adminToken)
                        .contentType("application/json").content(json(leadEdit)))
                .andExpect(status().isOk());

        flushAndClear();
        mockMvc.perform(get("/api/opportunities/" + id).header("Authorization", adminToken))
                .andExpect(jsonPath("$.title").value("UPS for plant - phase 2"))
                .andExpect(jsonPath("$.contactPerson").value("Anita Desai"))
                .andExpect(jsonPath("$.opportunityProducts[0].product.name").value("Inverter 5kVA"))
                .andExpect(jsonPath("$.opportunityBatteries[0].battery.name").value("Lithium 48V"));

        // The report: chosen columns, in order, with the CURRENT values.
        MvcResult export = perform(get("/api/opportunities/export")
                .param("activeOnly", "true").param("format", "csv")
                .param("columns", "company,contactPerson,contactPhone,contactEmail,products,batteries,date,stage,assignedEmployee"),
                adminToken, 200);

        List<List<String>> rows = csv(export);
        assertThat(rows.get(0)).containsExactly("Company", "Contact Person", "Contact Phone", "Contact Email",
                "Products", "Batteries", "Expected Closing Date", "Stage", "Assigned Employee");
        assertThat(rows).hasSize(2);
        assertThat(rows.get(1)).containsExactly("Sunrise Foods", "Anita Desai", "9000011111", "anita@sunrisefoods.test",
                "Inverter 5kVA x3", "Lithium 48V x1", newClosing, "IN PROGRESS", "Report Admin");
    }

    @Test
    void opportunityDetailEdits_areValidated() throws Exception {

        String closing = BusinessClock.today().plusDays(30).toString();
        Lead lead = storedLead("Validate Co", admin, productA, batteryA);

        long id = read(perform(post("/api/opportunities/convert/" + lead.getId()).contentType("application/json")
                .content(json(opportunityBody("IN PROGRESS", closing))), adminToken, 200)).get("id").asLong();

        Map<String, Object> badPhone = opportunityBody("IN PROGRESS", closing);
        badPhone.put("contactPhone", "12345");
        mockMvc.perform(put("/api/opportunities/" + id).header("Authorization", adminToken)
                        .contentType("application/json").content(json(badPhone)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Contact Phone must contain exactly 10 digits."));

        Map<String, Object> noBattery = opportunityBody("IN PROGRESS", closing);
        noBattery.put("batteries", List.of());
        mockMvc.perform(put("/api/opportunities/" + id).header("Authorization", adminToken)
                        .contentType("application/json").content(json(noBattery)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Please keep at least one Battery on the opportunity."));

        Map<String, Object> clearedPerson = opportunityBody("IN PROGRESS", closing);
        clearedPerson.put("contactPerson", "  ");
        mockMvc.perform(put("/api/opportunities/" + id).header("Authorization", adminToken)
                        .contentType("application/json").content(json(clearedPerson)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Contact Person is required."));

        // nothing was changed by the rejected edits
        flushAndClear();
        Opportunity stored = opportunityRepository.findById(id).orElseThrow();
        assertThat(stored.getContactPhone()).isEqualTo("9812345678");
        assertThat(stored.getOpportunityBatteries()).hasSize(1);
    }

    @Test
    void anEmployeeCannotEditAnotherEmployeesOpportunity() throws Exception {

        Opportunity ofA = storedOpportunity("A's deal", staffA, inProgress, productA, batteryA);

        Map<String, Object> edit = opportunityBody("IN PROGRESS", BusinessClock.today().plusDays(30).toString());
        edit.put("contactPerson", "Hijacked");

        mockMvc.perform(put("/api/opportunities/" + ofA.getId()).header("Authorization", staffBToken)
                        .contentType("application/json").content(json(edit)))
                .andExpect(status().isForbidden());

        flushAndClear();
        assertThat(opportunityRepository.findById(ofA.getId()).orElseThrow().getContactPerson()).isEqualTo("C");
    }

    // ------------------------------------ lists, filters, selection, export

    // Every date column of the opportunity report exports (In Progress and the
    // other stages): Excel shows dd/MM/yyyy and dd/MM/yyyy HH:mm as real date
    // cells; CSV stays ISO. 4 May / 7 June are used so a US-style month/day
    // swap would show.
    @Test
    void opportunityExports_writeEveryDateColumnInBritishFormatInExcel_andIsoInCsv() throws Exception {

        java.time.format.DateTimeFormatter british = java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
        java.time.format.DateTimeFormatter iso = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

        SalesStage postponed = salesStageService.getByType(SalesStageType.POSTPONED);
        SalesStage lost = salesStageService.getByType(SalesStageType.LOST);

        for (SalesStage stage : List.of(inProgress, postponed, lost)) {

            Opportunity o = storedOpportunity("Dates " + stage.getName(), staffA, stage, productA, batteryA);
            o.setExpectedClosingDate(java.time.LocalDate.of(2030, 5, 4));
            o.setPostponedReviewDate(java.time.LocalDate.of(2030, 6, 7));
            opportunityRepository.save(o);

            followUpRepository.save(FollowUp.builder()
                    .opportunity(o).employee(staffA).activityType(activityType).status(FollowUpStatus.PENDING)
                    .scheduledDate(LocalDateTime.of(2030, 5, 4, 9, 30)).remarks("Call about the quotation").build());

            flushAndClear();
            Opportunity stored = opportunityRepository.findById(o.getId()).orElseThrow();

            String columns = "title,date,nextFollowUp,postponedReviewDate,createdAt,updatedAt";

            MvcResult xlsx = perform(get("/api/opportunities/export")
                    .param("ids", o.getId().toString()).param("columns", columns).param("format", "xlsx"), adminToken, 200);

            try (org.apache.poi.ss.usermodel.Workbook wb = org.apache.poi.ss.usermodel.WorkbookFactory.create(
                    new java.io.ByteArrayInputStream(xlsx.getResponse().getContentAsByteArray()))) {

                org.apache.poi.ss.usermodel.Sheet sheet = wb.getSheetAt(0);
                org.apache.poi.ss.usermodel.Row header = sheet.getRow(0);
                org.apache.poi.ss.usermodel.Row row = sheet.getRow(1);
                var formatter = new org.apache.poi.ss.usermodel.DataFormatter(java.util.Locale.US);

                Map<String, String> shown = new LinkedHashMap<>();
                Map<String, String> pattern = new LinkedHashMap<>();
                for (int c = 0; c < header.getLastCellNum(); c++) {
                    shown.put(header.getCell(c).getStringCellValue(), formatter.formatCellValue(row.getCell(c)));
                    pattern.put(header.getCell(c).getStringCellValue(), row.getCell(c).getCellStyle().getDataFormatString());
                }

                assertThat(shown).as(stage.getName())
                        .containsEntry("Expected Closing Date", "04/05/2030")
                        .containsEntry("Next Follow-up", "04/05/2030 09:30")
                        .containsEntry("Postponed Review Date", "07/06/2030")
                        .containsEntry("Created Date", stored.getCreatedAt().format(british))
                        .containsEntry("Last Modified", stored.getUpdatedAt().format(british));

                assertThat(pattern).as(stage.getName())
                        .containsEntry("Expected Closing Date", "dd/mm/yyyy")
                        .containsEntry("Postponed Review Date", "dd/mm/yyyy")
                        .containsEntry("Next Follow-up", "dd/mm/yyyy hh:mm")
                        .containsEntry("Created Date", "dd/mm/yyyy hh:mm")
                        .containsEntry("Last Modified", "dd/mm/yyyy hh:mm");
            }

            List<List<String>> rows = csv(perform(get("/api/opportunities/export")
                    .param("ids", o.getId().toString()).param("columns", columns).param("format", "csv"), adminToken, 200));

            assertThat(rows.get(1)).as(stage.getName()).containsExactly(
                    "Dates " + stage.getName(), "2030-05-04", "2030-05-04 09:30:00", "2030-06-07",
                    stored.getCreatedAt().format(iso), stored.getUpdatedAt().format(iso));
        }
    }

    @Test
    void inProgressExport_matchesTheInProgressList_andAllMatchingSelectionCoversMoreThanOnePage() throws Exception {

        List<Opportunity> aInProgress = new ArrayList<>();

        for (int i = 1; i <= 105; i++) {
            aInProgress.add(storedOpportunity(String.format("A-%03d", i), staffA, inProgress, productA, batteryA));
        }

        for (int i = 1; i <= 3; i++) {
            storedOpportunity("A-WON-" + i, staffA, won, productA, batteryA);
        }

        for (int i = 1; i <= 5; i++) {
            storedOpportunity("B-" + i, staffB, inProgress, productB, batteryB);
        }

        flushAndClear();

        // The list: 105 for staff A, 100 per page.
        mockMvc.perform(get("/api/opportunities/in-progress").header("Authorization", adminToken)
                        .param("assignedEmployeeId", staffA.getId().toString()).param("size", "100"))
                .andExpect(jsonPath("$.totalElements").value(105))
                .andExpect(jsonPath("$.content.length()").value(100));

        // "Select all 105 matching" -> export: every one, no duplicates, no WON.
        MvcResult all = mockMvc.perform(get("/api/opportunities/export").header("Authorization", adminToken)
                        .param("activeOnly", "true").param("assignedEmployeeId", staffA.getId().toString())
                        .param("columns", "title,stage").param("format", "csv"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Export-Row-Count", "105"))
                .andReturn();

        List<List<String>> rows = csv(all);
        Set<String> titles = new HashSet<>();
        rows.subList(1, rows.size()).forEach(r -> titles.add(r.get(0)));
        assertThat(rows).hasSize(106);
        assertThat(titles).hasSize(105).allMatch(t -> t.startsWith("A-") && !t.startsWith("A-WON"));

        // ...minus two unticked rows (one of them from page 2).
        Long first = aInProgress.get(0).getId();
        Long onPageTwo = aInProgress.get(102).getId();

        MvcResult minus = mockMvc.perform(get("/api/opportunities/export").header("Authorization", adminToken)
                        .param("activeOnly", "true").param("assignedEmployeeId", staffA.getId().toString())
                        .param("excludeIds", first + "," + onPageTwo)
                        .param("columns", "title").param("format", "csv"))
                .andExpect(header().string("X-Export-Row-Count", "103"))
                .andReturn();

        List<String> remaining = csv(minus).stream().skip(1).map(r -> r.get(0)).toList();
        assertThat(remaining).hasSize(103).doesNotContain("A-001", "A-103");

        // The line items / next follow-up for 105 rows are loaded in a few
        // batched queries, not one (or two) per row.
        flushAndClear();
        org.hibernate.stat.Statistics stats = entityManager.getEntityManagerFactory()
                .unwrap(org.hibernate.SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();

        perform(get("/api/opportunities/export")
                .param("activeOnly", "true").param("assignedEmployeeId", staffA.getId().toString())
                .param("columns", "company,title,products,batteries,assignedEmployee,industry,nextFollowUp")
                .param("format", "csv"), adminToken, 200);

        long statements = stats.getPrepareStatementCount();
        stats.setStatisticsEnabled(false);
        assertThat(statements).isBetween(1L, 29L);

        // Without the active-stage restriction (the old In Progress export bug)
        // the WON ones would have been included.
        mockMvc.perform(get("/api/opportunities/export").header("Authorization", adminToken)
                        .param("assignedEmployeeId", staffA.getId().toString()).param("format", "csv"))
                .andExpect(header().string("X-Export-Row-Count", "108"));

    }

    // Every Opportunity export (any tab), XLSX: rows A-Z by organisation, case
    // insensitive, ties by id, blanks last, with S. No. 1..N matching that
    // order; the data columns are unchanged. CSV is sorted the same way but
    // keeps its original columns.
    @Test
    void export_isSortedAndIndexed_forEveryTab_xlsx_andCsvKeepsItsColumns() throws Exception {

        Opportunity zeta = storedOpportunity("zeta", staffA, inProgress, productA, batteryA);
        Opportunity alpha = storedOpportunity("Alpha", staffA, inProgress, productA, batteryA);
        Opportunity betaWon = storedOpportunity("beta", staffA, won, productA, batteryA);
        Opportunity betaInProgress = storedOpportunity("Beta", staffA, inProgress, productA, batteryA);
        Opportunity blank = storedOpportunity("blank", staffA, inProgress, productA, batteryA);
        blank.getLead().setCompanyName("  ");
        leadRepository.save(blank.getLead());
        flushAndClear();

        // In Progress tab
        List<List<String>> active = xlsx(mockMvc.perform(get("/api/opportunities/export")
                .header("Authorization", adminToken).param("activeOnly", "true")
                .param("columns", "company,title")).andReturn());
        assertThat(active.get(0)).containsExactly("S. No.", "Company", "Opportunity Title");
        assertThat(active.subList(1, active.size())).containsExactly(
                List.of("1", "Alpha Co", "Alpha"), List.of("2", "Beta Co", "Beta"),
                List.of("3", "zeta Co", "zeta"), List.of("4", "  ", "blank"));

        // Any other tab / the unfiltered list: WON included, same convention
        List<List<String>> all = xlsx(mockMvc.perform(get("/api/opportunities/export")
                .header("Authorization", adminToken).param("columns", "company,title")).andReturn());
        assertThat(all.subList(1, all.size())).extracting(r -> r.get(0))
                .containsExactly("1", "2", "3", "4", "5");
        assertThat(all.subList(1, all.size())).extracting(r -> r.get(2))
                .containsExactly("Alpha", "beta", "Beta", "zeta", "blank");

        // CSV: sorted, original columns (no S. No.)
        List<List<String>> csvRows = csv(mockMvc.perform(get("/api/opportunities/export")
                .header("Authorization", adminToken).param("columns", "company,title")
                .param("format", "csv")).andReturn());
        assertThat(csvRows.get(0)).containsExactly("Company", "Opportunity Title");
        assertThat(csvRows.subList(1, csvRows.size())).extracting(r -> r.get(1))
                .containsExactly("Alpha", "beta", "Beta", "zeta", "blank");
    }

    // Customers and Follow-ups follow the same XLSX convention as Opportunities:
    // A-Z by company (case-insensitive), S. No. 1..N in that order, other
    // columns unchanged.
    @Test
    void customerAndFollowUpExports_areSortedAndIndexed() throws Exception {

        String[] titles = {"zeta", "Alpha", "beta"};
        int n = 0;

        for (String t : titles) {

            Opportunity o = storedOpportunity(t, staffA, won, productA, batteryA);

            customerRepository.save(Customer.builder()
                    .customerCode("CUSTX" + (++n)).companyName(t + " Co").contactPerson("P")
                    .phone("9812300000").email("p@x.test").assignedEmployee(staffA).opportunity(o).build());

            followUpRepository.save(com.compact.crm.entity.FollowUp.builder()
                    .lead(o.getLead()).employee(staffA)
                    .activityType(activityType)
                    .status(com.compact.crm.enums.FollowUpStatus.PENDING)
                    .scheduledDate(java.time.LocalDateTime.now().plusDays(3)).remarks("r").build());
        }

        flushAndClear();

        List<List<String>> customers = xlsx(mockMvc.perform(get("/api/customers/export")
                .header("Authorization", adminToken)
                .param("columns", "customerCode,companyName")).andReturn());
        assertThat(customers.get(0)).containsExactly("S. No.", "Customer Code", "Company");
        assertThat(customers.subList(1, customers.size())).extracting(r -> r.get(0) + "|" + r.get(2))
                .containsExactly("1|Alpha Co", "2|beta Co", "3|zeta Co");

        List<List<String>> followUps = xlsx(mockMvc.perform(get("/api/followups/export")
                .header("Authorization", adminToken)).andReturn());
        assertThat(followUps.get(0).subList(0, 2)).containsExactly("S. No.", "Company");
        assertThat(followUps.subList(1, followUps.size())).extracting(r -> r.get(0) + "|" + r.get(1))
                .containsExactly("1|Alpha Co", "2|beta Co", "3|zeta Co");
    }

    // Ownership follows the Opportunity's OWN assignee (OWN-scope staff here, so
    // visibility really depends on it): after an Admin moves it A -> B, B can
    // open and list it and A cannot, the Lead still belongs to A, a Customer
    // converted afterwards goes to B, and a Customer converted earlier stays A's.
    @Test
    void reassignedOpportunity_isOwnedByTheNewAssignee_andCustomerConversionFollowsIt() throws Exception {

        String staffAToken = "Bearer " + jwtService.generateToken(new UserPrincipal(staffA));

        Opportunity moved = storedOpportunity("Moved", staffA, won, productA, batteryA);
        Opportunity convertedBefore = storedOpportunity("Before", staffA, won, productA, batteryA);
        Opportunity unrelated = storedOpportunity("Unrelated", staffA, inProgress, productA, batteryA);
        for (Opportunity o : List.of(moved, convertedBefore)) {
            o.getLead().setEmail("cust" + o.getId() + "@t.test");
            leadRepository.save(o.getLead());
        }
        flushAndClear();

        String convertBody = "{\"gstNumber\":\"27ABCDE1234F1Z5\",\"billingAddress\":\"Addr\",\"shippingAddress\":\"Addr\","
                + "\"products\":[{\"productId\":" + productA.getId() + ",\"quantity\":1}]}";

        // converted BEFORE the reassignment: owned by A
        mockMvc.perform(post("/api/customers/convert/" + convertedBefore.getId())
                        .header("Authorization", adminToken).contentType("application/json").content(convertBody))
                .andExpect(status().isOk());

        // A sees their own; B does not
        mockMvc.perform(get("/api/opportunities/" + moved.getId()).header("Authorization", staffAToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/opportunities/" + moved.getId()).header("Authorization", staffBToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/opportunities/" + moved.getId() + "/assigned-employee")
                        .header("Authorization", adminToken).contentType("application/json")
                        .content("{\"employeeId\":" + staffB.getId() + "}"))
                .andExpect(status().isOk());
        flushAndClear();

        // now B owns it and A does not - single GET and the list
        mockMvc.perform(get("/api/opportunities/" + moved.getId()).header("Authorization", staffBToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/opportunities/" + moved.getId()).header("Authorization", staffAToken))
                .andExpect(status().isForbidden());

        List<Long> bSees = ids(mockMvc.perform(get("/api/opportunities?size=100").header("Authorization", staffBToken))
                .andReturn());
        List<Long> aSees = ids(mockMvc.perform(get("/api/opportunities?size=100").header("Authorization", staffAToken))
                .andReturn());
        assertThat(bSees).containsExactly(moved.getId());
        assertThat(aSees).containsExactlyInAnyOrder(convertedBefore.getId(), unrelated.getId());

        // the Lead still belongs to A
        assertThat(leadRepository.findById(moved.getLead().getId()).orElseThrow().getAssignedEmployee().getId())
                .isEqualTo(staffA.getId());

        // converted AFTER: the Customer takes the Opportunity's current owner (B), not the Lead's (A)
        mockMvc.perform(post("/api/customers/convert/" + moved.getId())
                        .header("Authorization", adminToken).contentType("application/json").content(convertBody))
                .andExpect(status().isOk());
        flushAndClear();

        assertThat(customerRepository.findByOpportunity(opportunityRepository.findById(moved.getId()).orElseThrow())
                .orElseThrow().getAssignedEmployee().getId()).isEqualTo(staffB.getId());

        // the earlier Customer was not silently reassigned
        assertThat(customerRepository.findByOpportunity(opportunityRepository.findById(convertedBefore.getId()).orElseThrow())
                .orElseThrow().getAssignedEmployee().getId()).isEqualTo(staffA.getId());

        // and the unrelated Opportunity is untouched
        assertThat(opportunityRepository.findById(unrelated.getId()).orElseThrow().getAssignedEmployee().getId())
                .isEqualTo(staffA.getId());
    }

    private List<Long> ids(MvcResult result) throws Exception {

        List<Long> ids = new ArrayList<>();
        new com.fasterxml.jackson.databind.ObjectMapper().readTree(result.getResponse().getContentAsString())
                .get("content").forEach(n -> ids.add(n.get("id").asLong()));

        return ids;
    }

    private List<List<String>> xlsx(MvcResult result) throws Exception {

        List<List<String>> rows = new ArrayList<>();

        try (org.apache.poi.xssf.usermodel.XSSFWorkbook book = new org.apache.poi.xssf.usermodel.XSSFWorkbook(
                new java.io.ByteArrayInputStream(result.getResponse().getContentAsByteArray()))) {

            org.apache.poi.ss.usermodel.Sheet sheet = book.getSheetAt(0);
            org.apache.poi.ss.usermodel.DataFormatter fmt = new org.apache.poi.ss.usermodel.DataFormatter();

            for (int r = 0; r <= sheet.getLastRowNum(); r++) {
                List<String> cells = new ArrayList<>();
                for (int c = 0; c < sheet.getRow(r).getLastCellNum(); c++) {
                    cells.add(sheet.getRow(r).getCell(c) == null ? "" : fmt.formatCellValue(sheet.getRow(r).getCell(c)));
                }
                rows.add(cells);
            }
        }

        return rows;
    }

    @Test
    void multiValueFilters_areOrWithinAFilter_andAndAcrossFilters_inTheListAndTheExport() throws Exception {

        storedOpportunity("A-UPS-1", staffA, inProgress, productA, batteryA);
        storedOpportunity("A-UPS-2", staffA, won, productA, batteryB);
        storedOpportunity("A-INV-1", staffA, inProgress, productB, batteryB);
        storedOpportunity("B-UPS-1", staffB, inProgress, productA, batteryA);
        storedOpportunity("B-INV-1", staffB, inProgress, productB, batteryA);

        flushAndClear();

        // Single value - unchanged behavior.
        mockMvc.perform(get("/api/opportunities").header("Authorization", adminToken)
                        .param("productId", productA.getId().toString()))
                .andExpect(jsonPath("$.totalElements").value(3));

        // Several products: OR.
        mockMvc.perform(get("/api/opportunities").header("Authorization", adminToken)
                        .param("productId", productA.getId().toString(), productB.getId().toString()))
                .andExpect(jsonPath("$.totalElements").value(5));

        // Several stages: OR.
        mockMvc.perform(get("/api/opportunities").header("Authorization", adminToken)
                        .param("salesStageId", inProgress.getId().toString(), won.getId().toString()))
                .andExpect(jsonPath("$.totalElements").value(5));

        // Several employees AND several stages AND one battery.
        mockMvc.perform(get("/api/opportunities").header("Authorization", adminToken)
                        .param("assignedEmployeeId", staffA.getId().toString(), staffB.getId().toString())
                        .param("salesStageId", inProgress.getId().toString(), won.getId().toString())
                        .param("batteryId", batteryB.getId().toString()))
                .andExpect(jsonPath("$.totalElements").value(2));

        // Employee A AND product B -> only A-INV-1.
        mockMvc.perform(get("/api/opportunities").header("Authorization", adminToken)
                        .param("assignedEmployeeId", staffA.getId().toString())
                        .param("productId", productB.getId().toString()))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].title").value("A-INV-1"));

        // An empty value is "no restriction", not "match nothing".
        mockMvc.perform(get("/api/opportunities").header("Authorization", adminToken).param("productId", ""))
                .andExpect(jsonPath("$.totalElements").value(5));

        // The export applies exactly the same filters.
        MvcResult export = perform(get("/api/opportunities/export")
                .param("assignedEmployeeId", staffA.getId().toString(), staffB.getId().toString())
                .param("salesStageId", inProgress.getId().toString(), won.getId().toString())
                .param("batteryId", batteryB.getId().toString())
                .param("columns", "title").param("format", "csv"), adminToken, 200);

        assertThat(csv(export).stream().skip(1).map(r -> r.get(0)).toList())
                .containsExactlyInAnyOrder("A-UPS-2", "A-INV-1");
    }

    @Test
    void exportsNeverLeaveTheCallersScope_whateverIdsOrFiltersAreSent() throws Exception {

        Opportunity ofA = storedOpportunity("A-only", staffA, inProgress, productA, batteryA);
        storedOpportunity("B-1", staffB, inProgress, productA, batteryA);
        storedOpportunity("B-2", staffB, inProgress, productA, batteryA);

        flushAndClear();

        // B lists only their own...
        mockMvc.perform(get("/api/opportunities").header("Authorization", staffBToken))
                .andExpect(jsonPath("$.totalElements").value(2));

        // ...exports all matching -> only their own...
        MvcResult all = perform(get("/api/opportunities/export")
                .param("columns", "title").param("format", "csv"), staffBToken, 200);
        assertThat(csv(all).stream().skip(1).map(r -> r.get(0)).toList()).containsExactlyInAnyOrder("B-1", "B-2");

        // ...and cannot widen it with A's id or A as the assignee filter.
        MvcResult byIds = perform(get("/api/opportunities/export")
                .param("ids", ofA.getId().toString()).param("format", "csv"), staffBToken, 200);
        assertThat(csv(byIds)).hasSize(1);

        MvcResult byFilter = perform(get("/api/opportunities/export")
                .param("assignedEmployeeId", staffA.getId().toString()).param("format", "csv"), staffBToken, 200);
        assertThat(csv(byFilter)).hasSize(1);
    }

    @Test
    void leadFilters_acceptSeveralStatusesAndProducts() throws Exception {

        leadRepository.save(Lead.builder().companyName("F-New").contactPerson("x").phone("9000000001")
                .industry(industry).leadSource(leadSource).leadStatus(LeadStatus.NEW)
                .leadValidity(LeadValidity.VALID).assignedEmployee(admin).build());
        leadRepository.save(Lead.builder().companyName("F-Valid").contactPerson("x").phone("9000000002")
                .industry(industry).leadSource(leadSource).leadStatus(LeadStatus.VALID)
                .leadValidity(LeadValidity.VALID).assignedEmployee(admin).build());
        leadRepository.save(Lead.builder().companyName("F-Invalid").contactPerson("x").phone("9000000003")
                .industry(industry).leadSource(leadSource).leadStatus(LeadStatus.INVALID).invalidReason("spam")
                .leadValidity(LeadValidity.INVALID).assignedEmployee(admin).build());

        storedLead("F-UPS", admin, productA, batteryA);
        storedLead("F-INV", admin, productB, batteryB);

        flushAndClear();

        mockMvc.perform(get("/api/leads/report").header("Authorization", adminToken)
                        .param("search", "F-").param("statusGroup", "NEW", "INVALID"))
                .andExpect(jsonPath("$.totalElements").value(2));

        mockMvc.perform(get("/api/leads/report").header("Authorization", adminToken)
                        .param("productId", productA.getId().toString(), productB.getId().toString()))
                .andExpect(jsonPath("$.totalElements").value(2));

        mockMvc.perform(get("/api/leads/report").header("Authorization", adminToken)
                        .param("productId", productA.getId().toString(), productB.getId().toString())
                        .param("batteryId", batteryB.getId().toString()))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].companyName").value("F-INV"));
    }

    @Test
    void customerExport_offersTheWonOpportunitysProductsAndBatteries_andFollowsTheChosenColumns() throws Exception {

        Opportunity wonOpp = storedOpportunity("Won deal", admin, won, productB, batteryB);

        customerRepository.save(Customer.builder()
                .customerCode("CUST9001").companyName("Won deal Co").contactPerson("Asha")
                .phone("9812300000").email("asha@won.test").gstNumber("27ABCDE1234F1Z5")
                .assignedEmployee(admin).opportunity(wonOpp).build());

        flushAndClear();

        MvcResult export = perform(get("/api/customers/export")
                .param("productId", productB.getId().toString())
                .param("columns", "customerCode,companyName,products,batteries,gstNumber")
                .param("format", "csv"), adminToken, 200);

        List<List<String>> rows = csv(export);
        assertThat(rows.get(0)).containsExactly("Customer Code", "Company", "Products", "Batteries", "GST Number");
        assertThat(rows).hasSize(2);
        assertThat(rows.get(1)).containsExactly("CUST9001", "Won deal Co", "Inverter 5kVA x1", "Lithium 48V x1",
                "27ABCDE1234F1Z5");

        // The list response carries the same values for the table columns.
        mockMvc.perform(get("/api/customers").header("Authorization", adminToken)
                        .param("batteryId", batteryB.getId().toString()))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].opportunity.opportunityBatteries[0].battery.name").value("Lithium 48V"));

        // A product the customer does not have filters it out.
        mockMvc.perform(get("/api/customers").header("Authorization", adminToken)
                        .param("productId", productA.getId().toString()))
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void anOlderClientThatSendsNoColumns_stillGetsTheDefaultColumnSet() throws Exception {

        storedOpportunity("Default cols", admin, inProgress, productA, batteryA);
        flushAndClear();

        MvcResult export = perform(get("/api/opportunities/export").param("format", "csv"), adminToken, 200);

        assertThat(csv(export).get(0)).contains("Company", "Opportunity Title", "Products", "Batteries",
                "Expected Closing Date", "Stage", "Assigned Employee");
    }

    @Test
    void theNextFollowUpDateIsReportedForAnOpportunity() throws Exception {

        String closing = BusinessClock.today().plusDays(30).toString();
        Lead lead = storedLead("Next FU Co", admin, productA, batteryA);

        long id = read(perform(post("/api/opportunities/convert/" + lead.getId()).contentType("application/json")
                .content(json(opportunityBody("IN PROGRESS", closing))), adminToken, 200)).get("id").asLong();

        mockMvc.perform(get("/api/opportunities").header("Authorization", adminToken).param("search", "Next FU Co"))
                .andExpect(jsonPath("$.content[0].id").value(id))
                .andExpect(jsonPath("$.content[0].nextFollowUpDate").isNotEmpty());

        MvcResult export = perform(get("/api/opportunities/export").param("search", "Next FU Co")
                .param("columns", "title,nextFollowUp").param("format", "csv"), adminToken, 200);

        assertThat(csv(export).get(1).get(1)).isNotBlank();
    }

    @Test
    void previouslyNew_isInTheListAndTheExport_andALargeSelectionExportsOverPost() throws Exception {

        String closing = BusinessClock.today().plusDays(30).toString();

        Map<String, Object> first = opportunityBody("IN PROGRESS", closing);
        first.put("title", "A - was new");
        Map<String, Object> second = opportunityBody("IN PROGRESS", closing);
        second.put("title", "B - always in progress");

        long marked = read(perform(post("/api/opportunities/convert/" + storedLead("PrevNew Co", admin, productA, batteryA).getId())
                .contentType("application/json").content(json(first)), adminToken, 200))
                .get("id").asLong();
        long plain = read(perform(post("/api/opportunities/convert/" + storedLead("PrevNew Plain", admin, productA, batteryA).getId())
                .contentType("application/json").content(json(second)), adminToken, 200))
                .get("id").asLong();

        // as the NEW-stage retirement records it
        com.compact.crm.entity.Opportunity o = opportunityRepository.findById(marked).orElseThrow();
        o.setMigratedFromNewAt(java.time.LocalDateTime.now());
        opportunityRepository.save(o);
        entityManager.flush();

        mockMvc.perform(get("/api/opportunities").header("Authorization", adminToken).param("search", "PrevNew")
                        .param("sortBy", "title").param("sortDir", "asc"))
                .andExpect(jsonPath("$.content[0].id").value(marked))
                .andExpect(jsonPath("$.content[0].previouslyNew").value(true))
                .andExpect(jsonPath("$.content[1].id").value(plain))
                .andExpect(jsonPath("$.content[1].previouslyNew").value(false));

        // A cross-page selection far too large for a URL: the two real ids
        // plus 3,000 ids that match nothing. Sent as a POST form body; the
        // export is still scoped and filtered (unknown ids are ignored).
        StringBuilder ids = new StringBuilder(marked + "," + plain);
        for (long extra = 90_000_000L; extra < 90_003_000L; extra++) {
            ids.append(',').append(extra);
        }

        MvcResult export = perform(post("/api/opportunities/export")
                .contentType(org.springframework.http.MediaType.APPLICATION_FORM_URLENCODED)
                .content("format=csv&columns=title,previouslyNew&sortBy=title&sortDir=asc&ids=" + ids),
                adminToken, 200);

        List<List<String>> rows = csv(export);
        assertThat(rows.get(0)).containsExactly("Opportunity Title", "Previously New");
        assertThat(rows).hasSize(3);
        assertThat(rows.get(1).get(1)).isEqualTo("Yes");
        assertThat(rows.get(2).get(1)).isBlank();
    }

    // ------------------------------------------------- Backup Opportunities

    private org.apache.poi.ss.usermodel.Workbook backupWorkbook(MvcResult result) throws Exception {
        return org.apache.poi.ss.usermodel.WorkbookFactory.create(
                new java.io.ByteArrayInputStream(result.getResponse().getContentAsByteArray()));
    }

    @Test
    void backupOpportunities_isOneSheetWithEveryOpportunityOfEveryStage_ignoringAnyUiState() throws Exception {

        SalesStage lost = salesStageService.getByType(SalesStageType.LOST);
        SalesStage postponed = salesStageService.getByType(SalesStageType.POSTPONED);
        SalesStage dropped = salesStageService.getByType(SalesStageType.LEGACY_DROPPED);

        Opportunity running = storedOpportunity("Backup InProgress", staffA, inProgress, productA, batteryA);
        storedOpportunity("Backup Won", staffA, won, productB, batteryB);
        Opportunity lostOpp = storedOpportunity("Backup Lost", staffB, lost, productA, batteryA);
        storedOpportunity("Backup Postponed", staffB, postponed, productA, batteryA);
        storedOpportunity("Backup Dropped", admin, dropped, productA, batteryA);

        lostOpp.setLostReason("Price too high");
        // Awkward text: must stay inert text, never a formula; phone keeps +/leading zeros.
        running.setContactPerson("=HYPERLINK(\"http://evil.test\",\"x\")");
        running.setContactPhone("+0044 0123456789");
        opportunityRepository.save(lostOpp);
        opportunityRepository.save(running);
        // An opportunity with nothing optional filled in and no line items.
        opportunityRepository.save(Opportunity.builder().title("Backup Bare").build());
        flushAndClear();

        long total = opportunityRepository.count();

        // Filters, paging, selection and columns in the query string are ignored.
        MvcResult result = mockMvc.perform(get("/api/opportunities/backup")
                        .param("stageType", "WON").param("search", "nothing-matches")
                        .param("ids", "1").param("columns", "title").param("page", "3").param("size", "1")
                        .header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type",
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .andExpect(header().string("Content-Disposition",
                        org.hamcrest.Matchers.containsString("Backup%20Opportunities.xlsx")))
                .andExpect(header().string("X-Export-Row-Count", String.valueOf(total)))
                .andReturn();

        try (org.apache.poi.ss.usermodel.Workbook wb = backupWorkbook(result)) {

            assertThat(wb.getNumberOfSheets()).isEqualTo(1);
            org.apache.poi.ss.usermodel.Sheet sheet = wb.getSheetAt(0);
            assertThat(sheet.getSheetName()).isEqualTo("Opportunities");
            assertThat(sheet.getLastRowNum()).isEqualTo((int) total); // header + one row each

            List<String> headers = new ArrayList<>();
            sheet.getRow(0).forEach(c -> headers.add(c.getStringCellValue()));
            assertThat(headers).contains(
                    "Opportunity ID", "Company", "Opportunity Title", "Contact Person", "Contact Phone",
                    "Contact Email", "Products", "Batteries", "Value", "Expected Closing Date", "Stage",
                    "Sub-Status", "Assigned Employee", "Industry", "City", "State", "Lead Source", "Validity",
                    "Next Follow-up", "Postponed Review Date", "Postponed Reason", "Lost Reason",
                    "Previous Stage (retired)", "Created Date", "Last Modified");

            var formatter = new org.apache.poi.ss.usermodel.DataFormatter(java.util.Locale.US);
            Map<String, org.apache.poi.ss.usermodel.Row> byTitle = new LinkedHashMap<>();
            int titleCol = headers.indexOf("Opportunity Title");

            for (int r = 1; r <= sheet.getLastRowNum(); r++) {
                byTitle.put(formatter.formatCellValue(sheet.getRow(r).getCell(titleCol)), sheet.getRow(r));
            }

            assertThat(byTitle.keySet()).contains("Backup InProgress", "Backup Won", "Backup Lost",
                    "Backup Postponed", "Backup Dropped", "Backup Bare");

            org.apache.poi.ss.usermodel.Row lostRow = byTitle.get("Backup Lost");
            assertThat(formatter.formatCellValue(lostRow.getCell(headers.indexOf("Stage")))).isEqualToIgnoringCase("LOST");
            assertThat(formatter.formatCellValue(lostRow.getCell(headers.indexOf("Lost Reason")))).isEqualTo("Price too high");
            assertThat(formatter.formatCellValue(lostRow.getCell(headers.indexOf("Assigned Employee")))).isEqualTo("Staff B");
            assertThat(formatter.formatCellValue(lostRow.getCell(headers.indexOf("Industry")))).isEqualTo("Report Industry");
            assertThat(formatter.formatCellValue(lostRow.getCell(headers.indexOf("Lead Source")))).isEqualTo("Report Source");
            assertThat(formatter.formatCellValue(lostRow.getCell(headers.indexOf("Products")))).isEqualTo("Online UPS 10kVA x1");
            assertThat(formatter.formatCellValue(lostRow.getCell(headers.indexOf("Batteries")))).isEqualTo("SMF 12V 42Ah x1");

            org.apache.poi.ss.usermodel.Row runningRow = byTitle.get("Backup InProgress");
            var person = runningRow.getCell(headers.indexOf("Contact Person"));
            assertThat(person.getCellType()).isEqualTo(org.apache.poi.ss.usermodel.CellType.STRING);
            assertThat(person.getStringCellValue()).startsWith("=HYPERLINK");
            var phone = runningRow.getCell(headers.indexOf("Contact Phone"));
            assertThat(phone.getCellType()).isEqualTo(org.apache.poi.ss.usermodel.CellType.STRING);
            assertThat(phone.getStringCellValue()).isEqualTo("+0044 0123456789");
        }

        assertThat(opportunityRepository.count()).isEqualTo(total); // read-only
    }

    @Test
    void backupOpportunities_isAdminOnly_managerEmployeeAndAnonymousAreRefused() throws Exception {

        storedOpportunity("Backup Mine", staffB, inProgress, productA, batteryA);
        flushAndClear();

        Role managerRole = role("MANAGER", 50);
        for (String code : ALL_PERMISSIONS) {
            grant(managerRole, code, Scope.OWN);
        }
        Employee manager = employee("Report Manager", "report-manager@test.com", "9300000004", managerRole);
        String managerToken = "Bearer " + jwtService.generateToken(new UserPrincipal(manager));

        // Both hold OPPORTUNITY_EXPORT (granted in setUp): the role check, not
        // the permission, is what refuses them.
        perform(get("/api/opportunities/backup"), managerToken, 403);
        perform(get("/api/opportunities/backup"), staffBToken, 403);
        // Query-string tricks do not get around it either.
        perform(get("/api/opportunities/backup").param("ids", "1").param("format", "csv"), staffBToken, 403);

        mockMvc.perform(get("/api/opportunities/backup")).andExpect(status().isUnauthorized());

        // ADMIN still gets the workbook.
        perform(get("/api/opportunities/backup"), adminToken, 200);

        // Ordinary export keeps its permission-based behaviour for non-admins.
        perform(get("/api/opportunities/export"), staffBToken, 200);
        perform(get("/api/opportunities/export"), managerToken, 200);
        perform(get("/api/opportunities"), staffBToken, 200);
    }
}
