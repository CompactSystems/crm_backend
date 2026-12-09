package com.compact.crm.controller;

import com.compact.crm.entity.ActivityType;
import com.compact.crm.entity.Customer;
import com.compact.crm.entity.Employee;
import com.compact.crm.entity.FollowUp;
import com.compact.crm.entity.Industry;
import com.compact.crm.entity.Lead;
import com.compact.crm.entity.LeadSourceMaster;
import com.compact.crm.entity.Opportunity;
import com.compact.crm.entity.Permission;
import com.compact.crm.entity.Role;
import com.compact.crm.entity.RolePermission;
import com.compact.crm.enums.FollowUpStatus;
import com.compact.crm.enums.LeadStatus;
import com.compact.crm.enums.LeadValidity;
import com.compact.crm.enums.SalesStageType;
import com.compact.crm.enums.Scope;
import com.compact.crm.repository.ActivityTypeRepository;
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
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * Pre-deployment audit of the Opportunity-owns-its-assignee model.
 *
 * Roles: ADMIN (ALL), MANAGER (TEAM: the manager and their reports), EMPLOYEE (OWN).
 * Employees: admin; manager M with reports A and B; C outside M's team; an
 * inactive employee. Visibility is asserted against what the API returns, not
 * against the entity, so a stale Lead-based rule anywhere shows up here.
 * Every "nothing changed" assertion clears the persistence context first and
 * re-reads from the database.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class OpportunityOwnershipAuditApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private EntityManager em;
    @Autowired private JwtService jwtService;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private RoleRepository roleRepository;
    @Autowired private PermissionRepository permissionRepository;
    @Autowired private RolePermissionRepository rolePermissionRepository;
    @Autowired private IndustryRepository industryRepository;
    @Autowired private LeadSourceMasterRepository leadSourceMasterRepository;
    @Autowired private LeadRepository leadRepository;
    @Autowired private OpportunityRepository opportunityRepository;
    @Autowired private CustomerRepository customerRepository;
    @Autowired private FollowUpRepository followUpRepository;
    @Autowired private ActivityTypeRepository activityTypeRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private SalesStageService salesStageService;

    private static final List<String> CODES = List.of(
            "LEAD_VIEW", "LEAD_MANAGE", "LEAD_EXPORT", "OPPORTUNITY_VIEW", "OPPORTUNITY_MANAGE",
            "OPPORTUNITY_EXPORT", "CUSTOMER_VIEW", "CUSTOMER_MANAGE", "CUSTOMER_EXPORT",
            "FOLLOWUP_VIEW", "FOLLOWUP_MANAGE", "FOLLOWUP_EXPORT", "EMAIL_SEND", "ACTIVITY_VIEW");

    private Employee admin, manager, a, b, c, inactive;
    private String adminT, managerT, aT, bT, cT;
    private Industry industry;
    private LeadSourceMaster leadSource;
    private ActivityType call;

    @BeforeEach
    void setUp() {

        Role adminRole = role("ADMIN", 100);
        Role managerRole = role("MANAGER", 50);
        Role employeeRole = role("EMPLOYEE", 10);

        for (String code : CODES) {
            grant(adminRole, code, Scope.ALL);
            grant(managerRole, code, Scope.TEAM);
            grant(employeeRole, code, Scope.OWN);
        }

        // deletes: ADMIN only (the seeded policy, V5)
        grant(adminRole, "OPPORTUNITY_DELETE", Scope.ALL);
        grant(adminRole, "LEAD_DELETE", Scope.ALL);
        grant(adminRole, "EMPLOYEE_MANAGE", Scope.ALL);

        admin = emp("Audit Admin", "au-admin@t.test", "9320000001", adminRole, null);
        manager = emp("Audit Manager", "au-mgr@t.test", "9320000002", managerRole, null);
        a = emp("Audit A", "au-a@t.test", "9320000003", employeeRole, manager);
        b = emp("Audit B", "au-b@t.test", "9320000004", employeeRole, manager);
        c = emp("Audit C", "au-c@t.test", "9320000005", employeeRole, null);
        inactive = emp("Audit Gone", "au-gone@t.test", "9320000006", employeeRole, manager);
        inactive.setIsActive(false);
        employeeRepository.save(inactive);

        adminT = token(admin);
        managerT = token(manager);
        aT = token(a);
        bT = token(b);
        cT = token(c);

        industry = industryRepository.save(Industry.builder().name("Audit Industry").build());
        leadSource = leadSourceMasterRepository.save(LeadSourceMaster.builder().name("Audit Source").build());
        call = activityTypeRepository.save(ActivityType.builder().name("Audit Call").build());
        productRepository.save(com.compact.crm.entity.Product.builder().name("Audit Product").build());
    }

    // ------------------------------------------------------------ helpers

    private Role role(String name, int rank) {
        return roleRepository.findAll().stream().filter(r -> name.equals(r.getName())).findFirst()
                .orElseGet(() -> roleRepository.save(Role.builder().name(name).rank(rank).build()));
    }

    private void grant(Role role, String code, Scope scope) {

        Permission p = permissionRepository.findAll().stream().filter(x -> code.equals(x.getCode())).findFirst()
                .orElseGet(() -> permissionRepository.save(Permission.builder().code(code).build()));

        rolePermissionRepository.findAll().stream()
                .filter(rp -> rp.getRole().getId().equals(role.getId()) && rp.getPermission().getId().equals(p.getId()))
                .findFirst()
                .ifPresentOrElse(rp -> {
                    rp.setScope(scope);
                    rolePermissionRepository.save(rp);
                }, () -> rolePermissionRepository.save(
                        RolePermission.builder().role(role).permission(p).scope(scope).build()));
    }

    private Employee emp(String name, String email, String phone, Role role, Employee mgr) {
        return employeeRepository.save(Employee.builder()
                .name(name).email(email).phone(phone).password("x").role(role).manager(mgr).build());
    }

    private String token(Employee e) {
        return "Bearer " + jwtService.generateToken(new UserPrincipal(e));
    }

    private Lead lead(String company, Employee owner) {

        Lead lead = leadRepository.save(Lead.builder()
                .companyName(company).contactPerson("Contact").phone("1234567890")
                .email(company.toLowerCase().replace(" ", "") + "@audit.test")
                .city("Pune").state("MH").industry(industry).leadSource(leadSource)
                .leadStatus(LeadStatus.VALID).leadValidity(LeadValidity.VALID)
                .assignedEmployee(owner).build());

        followUpRepository.save(FollowUp.builder()
                .lead(lead).employee(owner != null ? owner : admin).activityType(call).status(FollowUpStatus.PENDING)
                .scheduledDate(LocalDateTime.now().plusDays(10)).remarks("Call to confirm").build());

        return lead;
    }

    private String body(String title, String extra) {
        return "{\"title\":\"" + title + "\",\"productValue\":1000,"
                + "\"expectedClosingDate\":\"" + BusinessClock.today().plusDays(20) + "\","
                + "\"salesStage\":\"IN PROGRESS\",\"leadValidity\":\"VALID\"" + (extra == null ? "" : "," + extra) + "}";
    }

    private Opportunity convert(String company, Employee leadOwner) throws Exception {

        Lead lead = lead(company, leadOwner);

        mockMvc.perform(post("/api/opportunities/convert/" + lead.getId())
                        .header("Authorization", adminT).contentType("application/json").content(body("Deal " + company, null)))
                .andExpect(r -> assertThat(r.getResponse().getStatus()).isEqualTo(200));

        em.flush();
        em.clear();

        return opportunityRepository.findAll().stream()
                .filter(o -> o.getLead().getId().equals(lead.getId())).findFirst().orElseThrow();
    }

    private int status(String method, String url, String token, String json) throws Exception {

        var req = switch (method) {
            case "GET" -> get(url);
            case "POST" -> post(url);
            case "PUT" -> put(url);
            default -> delete(url);
        };

        req = req.header("Authorization", token);

        if (json != null) {
            req = req.contentType("application/json").content(json);
        }

        return mockMvc.perform(req).andReturn().getResponse().getStatus();
    }

    private JsonNode json(String url, String token) throws Exception {
        MvcResult r = mockMvc.perform(get(url).header("Authorization", token)).andReturn();
        assertThat(r.getResponse().getStatus()).as(url).isEqualTo(200);
        return mapper.readTree(r.getResponse().getContentAsString());
    }

    private List<Long> listIds(String token) throws Exception {
        List<Long> ids = new ArrayList<>();
        json("/api/opportunities?size=200", token).get("content").forEach(n -> ids.add(n.get("id").asLong()));
        return ids;
    }

    private void reassign(Opportunity o, Employee to) throws Exception {
        assertThat(status("PUT", "/api/opportunities/" + o.getId() + "/assigned-employee", adminT,
                "{\"employeeId\":" + to.getId() + "}")).isEqualTo(200);
        em.flush();
        em.clear();
    }

    private Opportunity reload(Opportunity o) {
        em.flush();
        em.clear();
        return opportunityRepository.findById(o.getId()).orElseThrow();
    }

    private void setStage(Opportunity o, SalesStageType type) {
        Opportunity fresh = opportunityRepository.findById(o.getId()).orElseThrow();
        fresh.setSalesStage(salesStageService.getByType(type));
        opportunityRepository.save(fresh);
        em.flush();
        em.clear();
    }

    // ============================================================ A. conversion + independence

    @Test
    void A_conversionInheritsTheLeadsAssignee_thenReassignmentIsIndependentEverywhere() throws Exception {

        Opportunity o = convert("Alpha Corp", a);
        Opportunity bystander = convert("Bystander Ltd", a);
        Customer existing = null;

        assertThat(o.getAssignedEmployee().getId()).isEqualTo(a.getId());
        assertThat(listIds(aT)).contains(o.getId(), bystander.getId());
        assertThat(listIds(bT)).isEmpty();

        reassign(o, b);

        // persisted, and a repeated read agrees
        for (int i = 0; i < 2; i++) {
            Opportunity r = reload(o);
            assertThat(r.getAssignedEmployee().getId()).isEqualTo(b.getId());
            assertThat(r.getLead().getAssignedEmployee().getId()).isEqualTo(a.getId());   // Lead untouched
        }
        assertThat(reload(bystander).getAssignedEmployee().getId()).isEqualTo(a.getId());

        // detail + list: assignee is the Opportunity's, the Lead keeps A
        JsonNode detail = json("/api/opportunities/" + o.getId(), adminT);
        assertThat(detail.get("assignedEmployee").get("id").asLong()).isEqualTo(b.getId());
        assertThat(detail.get("lead").get("assignedEmployee").get("id").asLong()).isEqualTo(a.getId());

        // visibility follows the Opportunity
        assertThat(listIds(bT)).containsExactly(o.getId());
        assertThat(listIds(aT)).containsExactly(bystander.getId());
        assertThat(status("GET", "/api/opportunities/" + o.getId(), aT, null)).isEqualTo(403);
        assertThat(status("GET", "/api/opportunities/" + o.getId(), bT, null)).isEqualTo(200);

        // the Lead itself is still A's (B cannot open it, A can)
        assertThat(status("GET", "/api/leads/" + o.getLead().getId(), aT, null)).isEqualTo(200);
        assertThat(status("GET", "/api/leads/" + o.getLead().getId(), bT, null)).isEqualTo(403);

        // the assignee filter on the list uses the Opportunity owner
        List<Long> filteredB = new ArrayList<>();
        json("/api/opportunities?size=200&assignedEmployeeId=" + b.getId(), adminT).get("content")
                .forEach(n -> filteredB.add(n.get("id").asLong()));
        assertThat(filteredB).containsExactly(o.getId());

        // dashboard counts follow the Opportunity
        assertThat(json("/api/dashboard/stats", bT).get("opportunities").asLong()).isEqualTo(1);
        assertThat(json("/api/dashboard/stats", aT).get("opportunities").asLong()).isEqualTo(1);   // bystander only
        assertThat(existing).isNull();
    }

    @Test
    void A_managerScopeFollowsTheOpportunityOwner() throws Exception {

        Opportunity o = convert("Team Co", a);

        assertThat(status("GET", "/api/opportunities/" + o.getId(), managerT, null)).isEqualTo(200);   // A in team

        reassign(o, b);                                                                              // B in team too
        assertThat(status("GET", "/api/opportunities/" + o.getId(), managerT, null)).isEqualTo(200);
        assertThat(listIds(managerT)).contains(o.getId());

        reassign(o, c);                                                                              // C outside the team
        assertThat(status("GET", "/api/opportunities/" + o.getId(), managerT, null)).isEqualTo(403);
        assertThat(listIds(managerT)).doesNotContain(o.getId());
        assertThat(listIds(cT)).containsExactly(o.getId());
        assertThat(status("GET", "/api/opportunities/" + o.getId(), cT, null)).isEqualTo(200);

        // the original Lead is still in the manager's team
        assertThat(status("GET", "/api/leads/" + o.getLead().getId(), managerT, null)).isEqualTo(200);

        // ADMIN is never restricted
        assertThat(listIds(adminT)).contains(o.getId());
        assertThat(status("GET", "/api/opportunities/" + o.getId(), adminT, null)).isEqualTo(200);
    }

    // ============================================================ B/C. permissions + lifecycle

    @Test
    void B_reassignmentMatrix_byRole_andNoPartialWrites() throws Exception {

        Opportunity o = convert("Matrix Co", a);
        String leadExtra = "\"companyName\":\"Hacked Co\",\"assignedEmployeeId\":" + b.getId();

        // employees: any different assignee is refused on BOTH endpoints, with nothing changed
        for (String t : new String[]{aT, bT, cT}) {
            assertThat(status("PUT", "/api/opportunities/" + o.getId() + "/assigned-employee", t,
                    "{\"employeeId\":" + b.getId() + "}")).isIn(403);
            assertThat(status("PUT", "/api/opportunities/" + o.getId(), t,
                    body("Sneaky", "\"assignedEmployeeId\":" + b.getId()))).isIn(403);
        }

        // the Manager may assign within their team, but not to an employee outside it
        assertThat(status("PUT", "/api/opportunities/" + o.getId() + "/assigned-employee", managerT,
                "{\"employeeId\":" + c.getId() + "}")).isEqualTo(403);
        assertThat(status("PUT", "/api/opportunities/" + o.getId(), managerT,
                body("Sneaky", "\"assignedEmployeeId\":" + c.getId()))).isEqualTo(403);
        Opportunity r = reload(o);
        assertThat(r.getAssignedEmployee().getId()).isEqualTo(a.getId());
        assertThat(r.getTitle()).isEqualTo("Deal Matrix Co");

        // the owner (A) and the in-team manager: omitted / current id is fine, even with other edits
        for (String t : new String[]{aT, managerT}) {
            assertThat(status("PUT", "/api/opportunities/" + o.getId(), t, body("Edit by role", null))).isEqualTo(200);
            assertThat(status("PUT", "/api/opportunities/" + o.getId(), t,
                    body("Edit by role 2", "\"assignedEmployeeId\":" + a.getId()))).isEqualTo(200);
        }
        assertThat(reload(o).getAssignedEmployee().getId()).isEqualTo(a.getId());

        // crafted request: company rename + assignee together is refused whole
        assertThat(status("PUT", "/api/opportunities/" + o.getId(), aT, body("Crafted", leadExtra))).isEqualTo(403);
        r = reload(o);
        assertThat(r.getLead().getCompanyName()).isEqualTo("Matrix Co");
        assertThat(r.getAssignedEmployee().getId()).isEqualTo(a.getId());
        assertThat(r.getTitle()).isEqualTo("Edit by role 2");

        // admin: unknown id 404, inactive 400, no partial write even with other edits in the same request
        assertThat(status("PUT", "/api/opportunities/" + o.getId(), adminT,
                body("Admin edit", "\"assignedEmployeeId\":999999999"))).isEqualTo(404);
        assertThat(status("PUT", "/api/opportunities/" + o.getId(), adminT,
                body("Admin edit", "\"assignedEmployeeId\":" + inactive.getId()))).isEqualTo(400);
        r = reload(o);
        assertThat(r.getTitle()).isEqualTo("Edit by role 2");
        assertThat(r.getAssignedEmployee().getId()).isEqualTo(a.getId());

        // a failing validation elsewhere in the request leaves the assignee alone too
        assertThat(status("PUT", "/api/opportunities/" + o.getId(), adminT,
                body("Admin edit", "\"assignedEmployeeId\":" + b.getId()).replace("\"productValue\":1000,", "\"productValue\":null,")))
                .isIn(400, 422);
        assertThat(reload(o).getAssignedEmployee().getId()).isEqualTo(a.getId());

        // admin succeeds, and only the assignee (plus the requested edit) changed
        assertThat(status("PUT", "/api/opportunities/" + o.getId(), adminT,
                body("Admin edit", "\"assignedEmployeeId\":" + b.getId()))).isEqualTo(200);
        r = reload(o);
        assertThat(r.getAssignedEmployee().getId()).isEqualTo(b.getId());
        assertThat(r.getTitle()).isEqualTo("Admin edit");
        assertThat(r.getLead().getAssignedEmployee().getId()).isEqualTo(a.getId());
    }

    @Test
    void C_editsAndStatusFollowTheNewOwner_andHistoryIsAccurate() throws Exception {

        Opportunity o = convert("Lifecycle Co", a);
        reassign(o, b);

        // old owner can no longer edit or change status; new owner can
        assertThat(status("PUT", "/api/opportunities/" + o.getId(), aT, body("A edit", null))).isEqualTo(403);
        assertThat(status("PUT", "/api/opportunities/" + o.getId(), bT, body("B edit", null))).isEqualTo(200);
        assertThat(status("PUT", "/api/opportunities/" + o.getId(), bT,
                body("B edit", null).replace("\"IN PROGRESS\"", "\"LOST\"").replace("}", ",\"lostReason\":\"Price\"}")))
                .isEqualTo(200);
        assertThat(reload(o).getSalesStage().getName()).isEqualTo("LOST");

        // ordinary edits never produce a reassignment history row; the reassignment produced exactly one
        List<String> assignedRows = new ArrayList<>();
        mapper.readTree(mockMvc.perform(get("/api/activity?size=200").header("Authorization", adminT))
                        .andReturn().getResponse().getContentAsString())
                .path("content").forEach(n -> {
                    if ("assignedEmployee".equals(n.path("fieldName").asText(null))
                            && "OPPORTUNITY".equals(n.path("module").asText())
                            && n.path("entityId").asLong() == o.getId()) {
                        assignedRows.add(n.path("oldValue").asText() + "->" + n.path("newValue").asText());
                    }
                });
        assertThat(assignedRows).containsExactly("Audit A->Audit B");
    }

    @Test
    void C_deleteStillObeysTheDeletePolicy() throws Exception {

        Opportunity o = convert("Delete Co", a);
        reassign(o, b);

        for (String t : new String[]{aT, bT, managerT, cT}) {
            assertThat(status("DELETE", "/api/opportunities/" + o.getId(), t, null)).isIn(403);
        }
        assertThat(opportunityRepository.findById(o.getId())).isPresent();

        assertThat(status("DELETE", "/api/opportunities/" + o.getId(), adminT, null)).isEqualTo(200);
        em.flush();
        em.clear();
        assertThat(opportunityRepository.findById(o.getId())).isEmpty();
        // the Lead is untouched by deleting its Opportunity
        assertThat(leadRepository.findById(o.getLead().getId()).orElseThrow().getAssignedEmployee().getId())
                .isEqualTo(a.getId());
    }

    // ============================================================ D. customers

    private String convertBody(Long productId) {
        return "{\"gstNumber\":\"27ABCDE1234F1Z5\",\"billingAddress\":\"Addr\",\"shippingAddress\":\"Addr\","
                + "\"products\":[{\"productId\":" + productId + ",\"quantity\":1}]}";
    }

    @Test
    void D_customerConversion_followsTheOpportunityOwner_andNeverReassignsAnExistingCustomer() throws Exception {

        Long productId = productRepository.findAll().get(0).getId();

        Opportunity first = convert("Cust One", a);
        setStage(first, SalesStageType.WON);
        assertThat(status("POST", "/api/customers/convert/" + first.getId(), adminT, convertBody(productId))).isEqualTo(200);
        em.flush();
        em.clear();
        Customer before = customerRepository.findByOpportunity(opportunityRepository.findById(first.getId()).orElseThrow()).orElseThrow();
        assertThat(before.getAssignedEmployee().getId()).isEqualTo(a.getId());

        // reassign AFTER the customer exists: customer untouched, repeated conversion idempotent
        reassign(first, b);
        assertThat(status("POST", "/api/customers/convert/" + first.getId(), adminT, convertBody(productId))).isEqualTo(200);
        em.flush();
        em.clear();
        assertThat(customerRepository.findById(before.getId()).orElseThrow().getAssignedEmployee().getId())
                .isEqualTo(a.getId());
        assertThat(customerRepository.count()).isEqualTo(1);

        // an Opportunity reassigned BEFORE conversion hands its new owner to the Customer (Lead is C's no longer)
        Opportunity second = convert("Cust Two", a);
        setStage(second, SalesStageType.WON);
        reassign(second, c);
        assertThat(status("POST", "/api/customers/convert/" + second.getId(), adminT, convertBody(productId))).isEqualTo(200);
        em.flush();
        em.clear();
        Customer after = customerRepository.findByOpportunity(opportunityRepository.findById(second.getId()).orElseThrow()).orElseThrow();
        assertThat(after.getAssignedEmployee().getId()).isEqualTo(c.getId());
        assertThat(after.getOpportunity().getLead().getAssignedEmployee().getId()).isEqualTo(a.getId());

        // customer visibility follows the Customer's own assignee
        List<String> cCustomers = new ArrayList<>();
        json("/api/customers?size=100", cT).get("content").forEach(n -> cCustomers.add(n.get("companyName").asText()));
        assertThat(cCustomers).containsExactly("Cust Two");
    }

    // ============================================================ E. follow-ups

    private JsonNode followUps(String token) throws Exception {
        return json("/api/followups?size=500", token).get("content");
    }

    private List<Long> followUpIds(String token) throws Exception {
        List<Long> ids = new ArrayList<>();
        followUps(token).forEach(n -> ids.add(n.get("id").asLong()));
        return ids;
    }

    private String followUpBody(Long oppId, Long leadId, Employee who, String remarks) {
        return "{" + (oppId != null ? "\"opportunityId\":" + oppId + "," : "") + (leadId != null ? "\"leadId\":" + leadId + "," : "")
                + "\"employeeId\":" + who.getId() + ",\"activityTypeId\":" + call.getId()
                + ",\"status\":\"PENDING\",\"scheduledDate\":\"" + LocalDateTime.now().plusDays(5).withNano(0)
                + "\",\"remarks\":\"" + remarks + "\","
                + "\"nextActionDescription\":\"next\",\"nextFollowUpDate\":\"" + LocalDateTime.now().plusDays(6).withNano(0)
                + "\",\"nextActionActivityTypeId\":" + call.getId() + "}";
    }

    @Test
    void E_followUps_existingKeepTheirEmployee_newOnesFollowTheOpportunityOwner_leadOnlyUseTheLead() throws Exception {

        Opportunity o = convert("Follow Co", a);
        Lead leadOnly = lead("Lead Only Co", a);

        // before: A creates a follow-up on their Opportunity
        assertThat(status("POST", "/api/followups", aT, followUpBody(o.getId(), null, a, "before"))).isEqualTo(200);
        em.flush();
        em.clear();
        FollowUp old = followUpRepository.findByOpportunityId(o.getId()).stream()
                .filter(f -> "before".equals(f.getRemarks())).findFirst().orElseThrow();
        long oldCount = followUpRepository.findByOpportunityId(o.getId()).size();

        reassign(o, b);

        // existing follow-up keeps its employee and is not duplicated or lost
        em.clear();
        assertThat(followUpRepository.findById(old.getId()).orElseThrow().getEmployee().getId()).isEqualTo(a.getId());
        assertThat(followUpRepository.findByOpportunityId(o.getId())).hasSize((int) oldCount);

        // old owner can no longer add to it; new owner can
        assertThat(status("POST", "/api/followups", aT, followUpBody(o.getId(), null, a, "by old owner"))).isEqualTo(403);
        assertThat(status("POST", "/api/followups", bT, followUpBody(o.getId(), null, b, "after"))).isEqualTo(200);
        em.flush();
        em.clear();
        assertThat(followUpRepository.findByOpportunityId(o.getId())).hasSize((int) oldCount + 1);

        // list visibility follows the RECORD owner (existing design): B sees both, A sees neither
        assertThat(followUpIds(bT)).contains(old.getId());
        assertThat(followUpIds(aT)).doesNotContain(old.getId());
        assertThat(followUps(bT).toString()).contains("\"Follow Co\"".replace("\"", ""));

        // follow-up detail / edit / completion go by the same owner
        assertThat(status("GET", "/api/followups/" + old.getId(), aT, null)).isEqualTo(403);
        assertThat(status("GET", "/api/followups/" + old.getId(), bT, null)).isEqualTo(200);
        assertThat(status("GET", "/api/followups/opportunity/" + o.getId(), aT, null)).isEqualTo(403);
        assertThat(status("GET", "/api/followups/opportunity/" + o.getId(), bT, null)).isEqualTo(200);

        // Lead-only follow-ups still belong to the Lead's owner (A) - and not to B
        assertThat(status("POST", "/api/followups", aT, followUpBody(null, leadOnly.getId(), a, "lead-only")
                .replace(",\"nextActionDescription\":\"next\"", ""))).isEqualTo(200);
        assertThat(status("POST", "/api/followups", bT, followUpBody(null, leadOnly.getId(), b, "b on a's lead")
                .replace(",\"nextActionDescription\":\"next\"", ""))).isEqualTo(403);

        // the manager's follow-up list is restricted to the team's records (C owns nothing here)
        reassign(o, c);
        assertThat(followUpIds(managerT)).doesNotContain(old.getId());
        assertThat(followUpIds(cT)).contains(old.getId());
        assertThat(followUpIds(adminT)).contains(old.getId());
    }

    @Test
    void E_dashboardUpcomingFollowUps_useTheOpportunityOwner() throws Exception {

        // Overdue dashboard behaviour belongs to the dashboard work (its own tests
        // cover it); this test is about ownership only.
        Opportunity o = convert("Dash Co", a);

        FollowUp upcoming = followUpRepository.save(FollowUp.builder()
                .opportunity(o).employee(a).activityType(call).status(FollowUpStatus.PENDING)
                .scheduledDate(LocalDateTime.now().plusDays(3)).remarks("upcoming").build());
        em.flush();
        em.clear();

        reassign(o, b);

        var page = org.springframework.data.domain.PageRequest.of(0, 20);
        LocalDateTime now = LocalDateTime.now();

        assertThat(followUpRepository.findUpcomingForEmployees(now, List.of(b.getId()), page))
                .extracting("id").contains(upcoming.getId());
        assertThat(followUpRepository.findUpcomingForEmployees(now, List.of(a.getId()), page))
                .extracting("id").doesNotContain(upcoming.getId());
        // through the dashboard endpoint too (the new owner sees it, the old one does not)
        JsonNode bStats = json("/api/dashboard/stats", bT);
        JsonNode aStats = json("/api/dashboard/stats", aT);
        assertThat(bStats.toString()).contains(String.valueOf(upcoming.getId()));
        assertThat(aStats.toString()).doesNotContain("\"id\":" + upcoming.getId() + ",");
    }

    // ============================================================ F. reports, exports, messaging

    @Test
    void F_exportsReportsAndMessagingFollowTheOpportunityOwner() throws Exception {

        Opportunity o = convert("Export Co", a);
        reassign(o, b);

        // Opportunity export: assignee column = B, and only B's/admin's export contains it
        for (var pair : List.of(new Object[]{bT, 1}, new Object[]{aT, 0}, new Object[]{cT, 0}, new Object[]{adminT, 1})) {
            MvcResult res = mockMvc.perform(get("/api/opportunities/export").header("Authorization", (String) pair[0])
                    .param("columns", "company,assignedEmployee")).andReturn();
            assertThat(res.getResponse().getStatus()).isEqualTo(200);
            assertThat(res.getResponse().getHeader("X-Export-Row-Count")).isEqualTo(String.valueOf(pair[1]));

            if ((int) pair[1] == 1) {
                try (var wb = new org.apache.poi.xssf.usermodel.XSSFWorkbook(
                        new java.io.ByteArrayInputStream(res.getResponse().getContentAsByteArray()))) {
                    var row = wb.getSheetAt(0).getRow(1);
                    assertThat(row.getCell(0).getNumericCellValue()).isEqualTo(1.0);          // S. No.
                    assertThat(row.getCell(1).getStringCellValue()).isEqualTo("Export Co");
                    assertThat(row.getCell(2).getStringCellValue()).isEqualTo("Audit B");
                }
            }
        }

        // Lead export: the Lead is still A's
        MvcResult leadExport = mockMvc.perform(get("/api/leads/export").param("category", "ALL")
                .header("Authorization", aT)).andReturn();
        assertThat(leadExport.getResponse().getStatus()).isEqualTo(200);
        assertThat(leadExport.getResponse().getHeader("X-Export-Row-Count")).isEqualTo("1");

        // Full report (as admin): employee filter and assignee column use the Opportunity owner
        String reqB = "{\"from\":\"2020-01-01\",\"to\":\"2099-12-31\",\"recordTypes\":[\"OPPORTUNITY\"],\"employeeId\":" + b.getId() + "}";
        String reqA = reqB.replace("\"employeeId\":" + b.getId(), "\"employeeId\":" + a.getId());
        MvcResult fb = mockMvc.perform(post("/api/reports/full").header("Authorization", adminT)
                .contentType("application/json").content(reqB)).andReturn();
        MvcResult fa = mockMvc.perform(post("/api/reports/full").header("Authorization", adminT)
                .contentType("application/json").content(reqA)).andReturn();
        assertThat(fb.getResponse().getStatus()).isEqualTo(200);
        JsonNode rowsB = mapper.readTree(fb.getResponse().getContentAsString()).get("opportunities");
        assertThat(rowsB).hasSize(1);
        assertThat(rowsB.get(0).get("assignedEmployeeName").asText()).isEqualTo("Audit B");
        assertThat(mapper.readTree(fa.getResponse().getContentAsString()).get("opportunities")).isEmpty();

        // Follow-up export honours the owner scope: the Lead-level follow-up is still A's (1 row);
        // B owns the Opportunity, which has no follow-up of its own yet (0 rows)
        assertThat(mockMvc.perform(get("/api/followups/export").header("Authorization", aT)).andReturn()
                .getResponse().getHeader("X-Export-Row-Count")).isEqualTo("1");
        assertThat(mockMvc.perform(get("/api/followups/export").header("Authorization", bT)).andReturn()
                .getResponse().getHeader("X-Export-Row-Count")).isEqualTo("0");

        // Bulk e-mail recipient selection (target OPPORTUNITY): only the Opportunity's owner/admin may e-mail it
        String preview = "{\"target\":\"OPPORTUNITY\",\"ids\":[" + o.getId() + "]}";
        for (var pair : List.of(new Object[]{bT, true}, new Object[]{adminT, true}, new Object[]{aT, false},
                new Object[]{cT, false})) {
            MvcResult pr = mockMvc.perform(post("/api/bulk-email/preview").header("Authorization", (String) pair[0])
                    .contentType("application/json").content(preview)).andReturn();
            assertThat(pr.getResponse().getStatus()).isEqualTo(200);
            JsonNode rec = mapper.readTree(pr.getResponse().getContentAsString()).get("recipients").get(0);
            assertThat(rec.get("eligible").asBoolean()).as("e-mail eligibility for " + pair[0]).isEqualTo((boolean) pair[1]);
            if (!(boolean) pair[1]) {
                assertThat(rec.get("exclusionCode").asText()).isEqualTo("NOT_AVAILABLE");
            }
        }
    }

    // ReportController is @PreAuthorize("hasRole('ADMIN')") as a whole, so ReportService.generateLeadReport's
    // non-admin branch (which still scopes by the LEAD owner) cannot be reached over the API: every report is
    // an all-records admin report and the Opportunity owner never affects it. This pins both facts. If reports
    // are ever opened to non-admins, that branch must be revisited - it is a Lead-cohort funnel that looks each
    // Lead's Opportunity up by lead id, so it should stay on the Lead owner rather than the Opportunity owner.
    @Test
    void F_reports_areAdminOnly_andTheAdminLeadReportIgnoresTheOpportunityOwner() throws Exception {

        Opportunity o = convert("Cohort Co", a);
        setStage(o, SalesStageType.WON);
        reassign(o, b);

        String url = "/api/reports/leads?from=2020-01-01&to=2099-12-31";

        for (String t : new String[]{aT, bT, managerT, cT}) {
            assertThat(status("GET", url, t, null)).isEqualTo(403);
            assertThat(status("POST", "/api/reports/full", t,
                    "{\"from\":\"2020-01-01\",\"to\":\"2099-12-31\"}")).isEqualTo(403);
        }

        JsonNode rows = json(url, adminT);
        long won = 0;
        for (JsonNode r : rows) {
            won += r.get("won").asLong();
        }
        assertThat(won).isEqualTo(1);       // the WON Opportunity is counted once, whoever owns it now
    }

    // ============================================================ 13. null / missing ownership

    @Test
    void N_aNullOwner_neverCrashes_andNeverGrantsAccessToNonAdmins() throws Exception {

        Opportunity o = convert("Orphan Co", a);

        // simulate what ON DELETE SET NULL (or legacy data) leaves behind
        Opportunity fresh = opportunityRepository.findById(o.getId()).orElseThrow();
        fresh.setAssignedEmployee(null);
        opportunityRepository.save(fresh);
        em.flush();
        em.clear();

        // ADMIN keeps full access and can repair it; everyone else is simply refused (never a 500)
        assertThat(status("GET", "/api/opportunities/" + o.getId(), adminT, null)).isEqualTo(200);
        assertThat(listIds(adminT)).contains(o.getId());
        for (String t : new String[]{aT, bT, managerT, cT}) {
            assertThat(status("GET", "/api/opportunities/" + o.getId(), t, null)).isEqualTo(403);
            assertThat(listIds(t)).doesNotContain(o.getId());
            assertThat(status("PUT", "/api/opportunities/" + o.getId(), t, body("x", null))).isEqualTo(403);
        }
        assertThat(status("PUT", "/api/opportunities/" + o.getId(), adminT, body("Admin fix", null))).isEqualTo(200);
        assertThat(status("POST", "/api/followups", adminT, followUpBody(o.getId(), null, admin, "on orphan"))).isEqualTo(200);
        assertThat(status("GET", "/api/opportunities/export", adminT, null)).isEqualTo(200);
        assertThat(json("/api/dashboard/stats", adminT).get("opportunities").asLong()).isGreaterThanOrEqualTo(1);

        // ADMIN assigns an owner and everything is normal again
        reassign(o, b);
        assertThat(status("GET", "/api/opportunities/" + o.getId(), bT, null)).isEqualTo(200);
    }

    // ============================================================ employee deletion guard

    @Test
    void D_employeeWhoOnlyOwnsAnOpportunity_cannotBeDeleted() throws Exception {

        Opportunity o = convert("Guard Co", a);
        reassign(o, c);                      // C now owns an Opportunity but no Lead, Customer or follow-up

        int s = status("DELETE", "/api/employees/" + c.getId(), adminT, null);

        assertThat(s).isEqualTo(400);
        em.clear();
        assertThat(employeeRepository.findById(c.getId())).isPresent();
        assertThat(opportunityRepository.findById(o.getId()).orElseThrow().getAssignedEmployee().getId()).isEqualTo(c.getId());
    }
}
