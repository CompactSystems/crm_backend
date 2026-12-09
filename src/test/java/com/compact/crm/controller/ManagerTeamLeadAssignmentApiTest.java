package com.compact.crm.controller;

import com.compact.crm.entity.ActivityType;
import com.compact.crm.entity.Employee;
import com.compact.crm.entity.FollowUp;
import com.compact.crm.entity.Industry;
import com.compact.crm.entity.Lead;
import com.compact.crm.entity.LeadSourceMaster;
import com.compact.crm.entity.Opportunity;
import com.compact.crm.entity.Permission;
import com.compact.crm.entity.Product;
import com.compact.crm.entity.Role;
import com.compact.crm.entity.RolePermission;
import com.compact.crm.enums.FollowUpStatus;
import com.compact.crm.enums.LeadStatus;
import com.compact.crm.enums.LeadValidity;
import com.compact.crm.enums.Scope;
import com.compact.crm.repository.ActivityTypeRepository;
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
 * Manager-team Lead assignment, over real HTTP so the UI is never trusted.
 *
 * Roles mirror the seeded policy: ADMIN (ALL), MANAGER (TEAM = self + direct
 * reports), EMPLOYEE (OWN); EMPLOYEE_MANAGE is ADMIN only.
 * Employees: admin; manager M with reports A, B and an inactive report; a
 * second manager N with report D; C, an existing employee with no manager;
 * and manager P who has no reports at all (a team of one).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ManagerTeamLeadAssignmentApiTest {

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
    @Autowired private FollowUpRepository followUpRepository;
    @Autowired private ActivityTypeRepository activityTypeRepository;
    @Autowired private ProductRepository productRepository;

    private static final List<String> CODES = List.of(
            "LEAD_VIEW", "LEAD_MANAGE", "LEAD_EXPORT", "OPPORTUNITY_VIEW", "OPPORTUNITY_MANAGE",
            "OPPORTUNITY_EXPORT", "CUSTOMER_VIEW", "CUSTOMER_MANAGE", "CUSTOMER_EXPORT",
            "FOLLOWUP_VIEW", "FOLLOWUP_MANAGE", "FOLLOWUP_EXPORT", "EMAIL_SEND", "ACTIVITY_VIEW",
            "EMPLOYEE_VIEW");

    private Role adminRole, managerRole, employeeRole;
    private Employee admin, m, a, b, inactive, n, d, c, p;
    private String adminT, mT, aT, bT, nT, cT, pT;
    private Industry industry;
    private LeadSourceMaster leadSource;
    private ActivityType call;
    private Product product;

    @BeforeEach
    void setUp() {

        adminRole = role("ADMIN", 100);
        managerRole = role("MANAGER", 50);
        employeeRole = role("EMPLOYEE", 10);

        for (String code : CODES) {
            grant(adminRole, code, Scope.ALL);
            grant(managerRole, code, Scope.TEAM);
            if (!code.equals("EMPLOYEE_VIEW")) {
                grant(employeeRole, code, Scope.OWN);
            }
        }

        grant(adminRole, "EMPLOYEE_MANAGE", Scope.ALL);   // ADMIN only, as seeded in V2

        admin = emp("Team Admin", "tm-admin@t.test", "9330000001", adminRole, null);
        m = emp("Team Manager M", "tm-m@t.test", "9330000002", managerRole, null);
        a = emp("Team A", "tm-a@t.test", "9330000003", employeeRole, m);
        b = emp("Team B", "tm-b@t.test", "9330000004", employeeRole, m);
        inactive = emp("Team Gone", "tm-gone@t.test", "9330000005", employeeRole, m);
        inactive.setIsActive(false);
        employeeRepository.save(inactive);
        n = emp("Team Manager N", "tm-n@t.test", "9330000006", managerRole, null);
        d = emp("Team D", "tm-d@t.test", "9330000007", employeeRole, n);
        c = emp("Team C", "tm-c@t.test", "9330000008", employeeRole, null);
        p = emp("Team Manager P", "tm-p@t.test", "9330000009", managerRole, null);

        adminT = token(admin);
        mT = token(m);
        aT = token(a);
        bT = token(b);
        nT = token(n);
        cT = token(c);
        pT = token(p);

        industry = industryRepository.save(Industry.builder().name("Team Industry").build());
        leadSource = leadSourceMasterRepository.save(LeadSourceMaster.builder().name("Team Source").build());
        call = activityTypeRepository.save(ActivityType.builder().name("Team Call").build());
        product = productRepository.save(Product.builder().name("Team Product").build());
    }

    // ------------------------------------------------------------ helpers

    private Role role(String name, int rank) {
        return roleRepository.findAll().stream().filter(r -> name.equals(r.getName())).findFirst()
                .orElseGet(() -> roleRepository.save(Role.builder().name(name).rank(rank).build()));
    }

    private void grant(Role role, String code, Scope scope) {

        Permission perm = permissionRepository.findAll().stream().filter(x -> code.equals(x.getCode())).findFirst()
                .orElseGet(() -> permissionRepository.save(Permission.builder().code(code).build()));

        rolePermissionRepository.findAll().stream()
                .filter(rp -> rp.getRole().getId().equals(role.getId()) && rp.getPermission().getId().equals(perm.getId()))
                .findFirst()
                .ifPresentOrElse(rp -> {
                    rp.setScope(scope);
                    rolePermissionRepository.save(rp);
                }, () -> rolePermissionRepository.save(
                        RolePermission.builder().role(role).permission(perm).scope(scope).build()));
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
                .email(company.toLowerCase().replace(" ", "") + "@team.test")
                .city("Pune").state("MH").industry(industry).leadSource(leadSource)
                .leadStatus(LeadStatus.VALID).leadValidity(LeadValidity.VALID)
                .assignedEmployee(owner).build());

        followUpRepository.save(FollowUp.builder()
                .lead(lead).employee(owner).activityType(call).status(FollowUpStatus.PENDING)
                .scheduledDate(LocalDateTime.now().plusDays(10)).remarks("Call to confirm").build());

        return lead;
    }

    private String leadBody(String company, Long assignee) {
        return "{\"companyName\":\"" + company + "\",\"contactPerson\":\"Contact\",\"designation\":\"Head\","
                + "\"phone\":\"1234567890\",\"city\":\"Pune\",\"state\":\"MH\","
                + "\"industryId\":" + industry.getId() + ",\"leadSourceId\":" + leadSource.getId() + ","
                + "\"leadStatus\":\"VALID\",\"assignedEmployeeId\":" + assignee + ","
                + "\"products\":[{\"productId\":" + product.getId() + ",\"quantity\":1}]}";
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

    private Lead reload(Lead lead) {
        em.flush();
        em.clear();
        return leadRepository.findById(lead.getId()).orElseThrow();
    }

    private List<Long> leadIds(String token) throws Exception {
        List<Long> ids = new ArrayList<>();
        json("/api/leads?size=200", token).get("content").forEach(x -> ids.add(x.get("id").asLong()));
        return ids;
    }

    private int assign(Lead lead, Employee to, String token) throws Exception {
        return status("PUT", "/api/leads/" + lead.getId(), token, leadBody(lead.getCompanyName(), to.getId()));
    }

    // ============================================================ assignment

    @Test
    void admin_canAssignALeadToAnyActiveEmployee() throws Exception {

        Lead lead = lead("Admin Assign Co", a);

        assertThat(assign(lead, d, adminT)).isEqualTo(200);                 // another manager's report
        assertThat(reload(lead).getAssignedEmployee().getId()).isEqualTo(d.getId());

        assertThat(assign(lead, c, adminT)).isEqualTo(200);                 // an employee with no manager
        assertThat(reload(lead).getAssignedEmployee().getId()).isEqualTo(c.getId());
    }

    @Test
    void manager_canAssignAndReassignWithinTheirTeam_includingThemselves() throws Exception {

        Lead lead = lead("Team Assign Co", a);

        assertThat(assign(lead, b, mT)).isEqualTo(200);
        assertThat(reload(lead).getAssignedEmployee().getId()).isEqualTo(b.getId());

        assertThat(assign(lead, m, mT)).isEqualTo(200);                     // self is part of the team
        assertThat(reload(lead).getAssignedEmployee().getId()).isEqualTo(m.getId());

        assertThat(assign(lead, a, mT)).isEqualTo(200);
        assertThat(reload(lead).getAssignedEmployee().getId()).isEqualTo(a.getId());
    }

    @Test
    void manager_cannotAssignOutsideTheTeam_andTheLeadIsLeftUntouched() throws Exception {

        Lead lead = lead("Fence Co", a);

        assertThat(assign(lead, d, mT)).isEqualTo(403);                     // another manager's report
        assertThat(assign(lead, n, mT)).isEqualTo(403);                     // another manager
        assertThat(assign(lead, c, mT)).isEqualTo(403);                     // employee with no manager
        assertThat(assign(lead, admin, mT)).isEqualTo(403);                 // an admin

        assertThat(reload(lead).getAssignedEmployee().getId()).isEqualTo(a.getId());
    }

    @Test
    void manager_rejectedAssignmentDoesNotPartiallyApplyOtherEdits() throws Exception {

        Lead lead = lead("Atomic Co", a);

        assertThat(status("PUT", "/api/leads/" + lead.getId(), mT,
                leadBody("Renamed By Rejected Edit", d.getId()))).isEqualTo(403);

        Lead stored = reload(lead);
        assertThat(stored.getCompanyName()).isEqualTo("Atomic Co");
        assertThat(stored.getAssignedEmployee().getId()).isEqualTo(a.getId());
    }

    @Test
    void manager_cannotAssignToAnInactiveTeamMember() throws Exception {

        Lead lead = lead("Inactive Target Co", a);

        assertThat(assign(lead, inactive, mT)).isEqualTo(400);
        assertThat(assign(lead, inactive, adminT)).isEqualTo(400);

        assertThat(reload(lead).getAssignedEmployee().getId()).isEqualTo(a.getId());
    }

    @Test
    void managerWithNoReports_hasATeamOfOne() throws Exception {

        Lead lead = lead("Solo Co", p);

        assertThat(json("/api/employees", pT)).hasSize(1);
        assertThat(assign(lead, p, pT)).isEqualTo(200);                     // unchanged / self
        assertThat(assign(lead, a, pT)).isEqualTo(403);                     // not on P's team
        assertThat(reload(lead).getAssignedEmployee().getId()).isEqualTo(p.getId());
    }

    // ============================================================ isolation

    @Test
    void manager_cannotReachAnotherManagersRestrictedRecords() throws Exception {

        Lead others = lead("N Team Lead", d);
        Lead mine = lead("M Team Lead", a);

        assertThat(status("GET", "/api/leads/" + others.getId(), mT, null)).isEqualTo(403);
        assertThat(assign(others, a, mT)).isEqualTo(403);                   // cannot pull it into their team
        assertThat(status("GET", "/api/followups/lead/" + others.getId(), mT, null)).isEqualTo(403);
        assertThat(leadIds(mT)).containsExactly(mine.getId());

        assertThat(status("GET", "/api/leads/" + mine.getId(), nT, null)).isEqualTo(403);
        assertThat(leadIds(nT)).containsExactly(others.getId());

        assertThat(reload(others).getAssignedEmployee().getId()).isEqualTo(d.getId());
    }

    @Test
    void manager_seesOnlyTheirOwnTeamInTheEmployeeRoster() throws Exception {

        List<Long> ids = new ArrayList<>();
        json("/api/employees", mT).forEach(x -> ids.add(x.get("id").asLong()));

        assertThat(ids).containsExactlyInAnyOrder(m.getId(), a.getId(), b.getId(), inactive.getId());

        List<Long> adminIds = new ArrayList<>();
        json("/api/employees", adminT).forEach(x -> adminIds.add(x.get("id").asLong()));
        assertThat(adminIds).contains(m.getId(), n.getId(), d.getId(), c.getId(), p.getId(), admin.getId());

        assertThat(status("GET", "/api/employees", aT, null)).isEqualTo(403);
    }

    @Test
    void manager_cannotChangeTeamsOrPrivileges() throws Exception {

        String promote = "{\"name\":\"X\",\"email\":\"x@t.test\",\"phone\":\"9330000099\",\"role\":\"ADMIN\"}";

        // someone else's record, including adding C to M's own team
        assertThat(status("PUT", "/api/employees/" + c.getId(), mT,
                "{\"name\":\"Team C\",\"email\":\"tm-c@t.test\",\"phone\":\"9330000008\",\"role\":\"EMPLOYEE\",\"managerId\":"
                        + m.getId() + "}")).isEqualTo(403);
        assertThat(status("PUT", "/api/employees/" + d.getId(), mT,
                "{\"name\":\"Team D\",\"email\":\"tm-d@t.test\",\"phone\":\"9330000007\",\"role\":\"EMPLOYEE\",\"managerId\":"
                        + m.getId() + "}")).isEqualTo(403);
        assertThat(status("PUT", "/api/employees/" + n.getId(), mT, promote)).isEqualTo(403);
        assertThat(status("POST", "/api/employees", mT,
                "{\"name\":\"New\",\"email\":\"new@t.test\",\"phone\":\"9330000098\",\"password\":\"pw123456\","
                        + "\"role\":\"EMPLOYEE\",\"managerId\":" + m.getId() + "}")).isEqualTo(403);
        assertThat(status("DELETE", "/api/employees/" + a.getId(), mT, null)).isEqualTo(403);

        // their own record: profile fields may change, role/manager are admin-only and ignored
        status("PUT", "/api/employees/" + m.getId(), mT,
                "{\"name\":\"Team Manager M\",\"email\":\"tm-m@t.test\",\"phone\":\"9330000002\",\"role\":\"ADMIN\"}");

        em.flush();
        em.clear();

        assertThat(employeeRepository.findById(m.getId()).orElseThrow().getRoleName()).isEqualTo("MANAGER");
        assertThat(employeeRepository.findById(c.getId()).orElseThrow().getManagerId()).isNull();
        assertThat(employeeRepository.findById(d.getId()).orElseThrow().getManagerId()).isEqualTo(n.getId());
        assertThat(employeeRepository.findByManagerId(m.getId())).extracting(Employee::getId)
                .containsExactlyInAnyOrder(a.getId(), b.getId(), inactive.getId());
    }

    @Test
    void admin_isTheOnlyOneWhoCanBuildATeam() throws Exception {

        assertThat(status("PUT", "/api/employees/" + c.getId(), adminT,
                "{\"name\":\"Team C\",\"email\":\"tm-c@t.test\",\"phone\":\"9330000008\",\"role\":\"EMPLOYEE\",\"managerId\":"
                        + m.getId() + "}")).isEqualTo(200);

        em.flush();
        em.clear();
        assertThat(employeeRepository.findById(c.getId()).orElseThrow().getManagerId()).isEqualTo(m.getId());

        // and C is now assignable by M
        Lead lead = lead("Newly Teamed Co", a);
        assertThat(assign(lead, c, mT)).isEqualTo(200);
    }

    // ============================================================ employees cannot bypass

    @Test
    void employee_cannotAssignToAnyoneElse_viaUpdateOrCreate() throws Exception {

        Lead lead = lead("Own Lead Co", a);

        assertThat(assign(lead, b, aT)).isEqualTo(403);                     // teammate
        assertThat(assign(lead, c, aT)).isEqualTo(403);
        assertThat(assign(lead, m, aT)).isEqualTo(403);                     // even their own manager
        assertThat(reload(lead).getAssignedEmployee().getId()).isEqualTo(a.getId());

        // create for someone else is refused, for self works
        assertThat(status("POST", "/api/leads", aT, leadBody("Dumped On B", b.getId()))).isEqualTo(403);
        assertThat(status("POST", "/api/leads", aT, leadBody("Dumped On M", m.getId()))).isEqualTo(403);
        assertThat(status("POST", "/api/leads", aT, leadBody("Mine", a.getId()))).isEqualTo(200);

        // an ordinary edit that re-submits the current owner keeps working
        assertThat(assign(lead, a, aT)).isEqualTo(200);

        // and a lead that is not theirs is still unreachable
        Lead bs = lead("B Lead Co", b);
        assertThat(assign(bs, a, aT)).isEqualTo(403);                       // cannot pull it to themselves
        assertThat(status("GET", "/api/leads/" + bs.getId(), aT, null)).isEqualTo(403);
        assertThat(reload(bs).getAssignedEmployee().getId()).isEqualTo(b.getId());
    }

    // ============================================================ creation rule

    @Test
    void creation_followsTheCallersScope() throws Exception {

        // ADMIN: anyone
        assertThat(status("POST", "/api/leads", adminT, leadBody("Created For D", d.getId()))).isEqualTo(200);

        // MANAGER: self (the form's default) or a direct report, never outside the team
        assertThat(status("POST", "/api/leads", mT, leadBody("Created For M", m.getId()))).isEqualTo(200);
        assertThat(status("POST", "/api/leads", mT, leadBody("Created For A", a.getId()))).isEqualTo(200);
        assertThat(status("POST", "/api/leads", mT, leadBody("Created For D By M", d.getId()))).isEqualTo(403);
        assertThat(status("POST", "/api/leads", mT, leadBody("Created For C By M", c.getId()))).isEqualTo(403);
        assertThat(status("POST", "/api/leads", mT, leadBody("Created For Gone", inactive.getId()))).isEqualTo(400);

        // EMPLOYEE with no manager (existing data) is unaffected
        assertThat(status("POST", "/api/leads", cT, leadBody("Created By C", c.getId()))).isEqualTo(200);

        assertThat(leadRepository.findAll()).extracting(Lead::getCompanyName)
                .doesNotContain("Created For D By M", "Created For C By M", "Created For Gone", "Dumped On B");
    }

    // ============================================================ downstream rules

    @Test
    void reassigningALead_leavesItsExistingFollowUpsWhereTheyWere() throws Exception {

        Lead lead = lead("Followed Co", a);

        assertThat(assign(lead, b, mT)).isEqualTo(200);
        em.flush();
        em.clear();

        List<FollowUp> followUps = followUpRepository.findByLeadId(lead.getId());
        assertThat(followUps).hasSize(1);
        assertThat(followUps.get(0).getEmployee().getId()).isEqualTo(a.getId());   // history untouched
        assertThat(leadRepository.findById(lead.getId()).orElseThrow().getAssignedEmployee().getId()).isEqualTo(b.getId());
    }

    @Test
    void conversion_inheritsTheCurrentLeadOwner_andOpportunityOwnershipStaysIndependent() throws Exception {

        Lead lead = lead("Convert Co", a);

        assertThat(assign(lead, b, mT)).isEqualTo(200);                     // manager distributes the lead
        em.flush();
        em.clear();

        String convert = "{\"title\":\"Deal\",\"productValue\":1000,\"expectedClosingDate\":\""
                + BusinessClock.today().plusDays(20) + "\",\"salesStage\":\"IN PROGRESS\",\"leadValidity\":\"VALID\"}";
        assertThat(status("POST", "/api/opportunities/convert/" + lead.getId(), bT, convert)).isEqualTo(200);

        em.flush();
        em.clear();
        Opportunity opp = opportunityRepository.findAll().stream()
                .filter(o -> o.getLead().getId().equals(lead.getId())).findFirst().orElseThrow();
        assertThat(opp.getAssignedEmployee().getId()).isEqualTo(b.getId());            // inherited at conversion

        // a Manager may reassign it within their own team, never outside it; an Admin may
        // reassign anywhere - and the Lead's owner stays put every time
        assertThat(status("PUT", "/api/opportunities/" + opp.getId() + "/assigned-employee", mT,
                "{\"employeeId\":" + d.getId() + "}")).isEqualTo(403);
        assertThat(status("PUT", "/api/opportunities/" + opp.getId() + "/assigned-employee", mT,
                "{\"employeeId\":" + a.getId() + "}")).isEqualTo(200);
        assertThat(status("PUT", "/api/opportunities/" + opp.getId() + "/assigned-employee", adminT,
                "{\"employeeId\":" + d.getId() + "}")).isEqualTo(200);

        em.flush();
        em.clear();
        assertThat(opportunityRepository.findById(opp.getId()).orElseThrow().getAssignedEmployee().getId()).isEqualTo(d.getId());
        assertThat(leadRepository.findById(lead.getId()).orElseThrow().getAssignedEmployee().getId()).isEqualTo(b.getId());
    }

    // ------------------------------------------------ Opportunity assignment

    private Opportunity opportunityOf(Lead lead, String token) throws Exception {

        String convert = "{\"title\":\"Deal\",\"productValue\":1000,\"expectedClosingDate\":\""
                + BusinessClock.today().plusDays(20) + "\",\"salesStage\":\"IN PROGRESS\",\"leadValidity\":\"VALID\"}";
        assertThat(status("POST", "/api/opportunities/convert/" + lead.getId(), token, convert)).isEqualTo(200);
        em.flush();
        em.clear();
        return opportunityRepository.findAll().stream()
                .filter(o -> o.getLead().getId().equals(lead.getId())).findFirst().orElseThrow();
    }

    private Long ownerOf(Opportunity o) {
        em.flush();
        em.clear();
        return opportunityRepository.findById(o.getId()).orElseThrow().getAssignedEmployee().getId();
    }

    private String assignTo(Employee e) {
        return "{\"employeeId\":" + e.getId() + "}";
    }

    @Test
    void manager_canReassignAnOpportunityToThemselvesOrAnActiveReport_leadUntouched() throws Exception {

        Lead lead = lead("Opp Team Co", a);
        Opportunity opp = opportunityOf(lead, aT);
        String url = "/api/opportunities/" + opp.getId() + "/assigned-employee";

        assertThat(status("PUT", url, mT, assignTo(b))).isEqualTo(200);
        assertThat(ownerOf(opp)).isEqualTo(b.getId());

        assertThat(status("PUT", url, mT, assignTo(m))).isEqualTo(200);
        assertThat(ownerOf(opp)).isEqualTo(m.getId());

        assertThat(leadRepository.findById(lead.getId()).orElseThrow().getAssignedEmployee().getId()).isEqualTo(a.getId());
    }

    @Test
    void manager_cannotAssignAnOpportunityOutsideTheTeam_orToAnInactiveOrUnknownEmployee() throws Exception {

        Opportunity opp = opportunityOf(lead("Opp Fence Co", a), aT);
        String url = "/api/opportunities/" + opp.getId() + "/assigned-employee";

        for (Employee outside : new Employee[]{d, c, n, admin}) {
            assertThat(status("PUT", url, mT, assignTo(outside))).as(outside.getName()).isEqualTo(403);
        }
        assertThat(status("PUT", url, mT, assignTo(inactive))).isEqualTo(400);
        assertThat(status("PUT", url, mT, "{\"employeeId\":999999999}")).isEqualTo(403);   // not in the team
        assertThat(status("PUT", url, mT, "{}")).isEqualTo(400);

        assertThat(ownerOf(opp)).isEqualTo(a.getId());
    }

    @Test
    void manager_cannotReassignAnotherTeamsOpportunity_evenToTheirOwnTeam() throws Exception {

        Opportunity opp = opportunityOf(lead("Opp Foreign Co", d), nT);   // N's team
        String url = "/api/opportunities/" + opp.getId() + "/assigned-employee";

        assertThat(status("PUT", url, mT, assignTo(a))).isEqualTo(403);
        assertThat(status("PUT", url, mT, assignTo(m))).isEqualTo(403);
        assertThat(ownerOf(opp)).isEqualTo(d.getId());
    }

    @Test
    void manager_canReassignFromTheEditForm_andAnOutOfTeamEditChangesNothing() throws Exception {

        Opportunity opp = opportunityOf(lead("Opp Edit Co", a), aT);
        String url = "/api/opportunities/" + opp.getId();
        String edit = "{\"title\":\"Edited\",\"productValue\":1000,\"expectedClosingDate\":\""
                + BusinessClock.today().plusDays(20)
                + "\",\"salesStage\":\"IN PROGRESS\",\"leadValidity\":\"VALID\",\"assignedEmployeeId\":";

        // outside the team: refused as a whole - the title edit is not applied either
        assertThat(status("PUT", url, mT, edit + d.getId() + "}")).isEqualTo(403);
        em.flush();
        em.clear();
        assertThat(opportunityRepository.findById(opp.getId()).orElseThrow().getTitle()).isNotEqualTo("Edited");
        assertThat(ownerOf(opp)).isEqualTo(a.getId());

        assertThat(status("PUT", url, mT, edit + b.getId() + "}")).isEqualTo(200);
        em.flush();
        em.clear();
        Opportunity saved = opportunityRepository.findById(opp.getId()).orElseThrow();
        assertThat(saved.getTitle()).isEqualTo("Edited");
        assertThat(saved.getAssignedEmployee().getId()).isEqualTo(b.getId());
    }

    @Test
    void employee_cannotReassignOwnOrAnyOpportunity_andManagerNeverGainsAdminPowers() throws Exception {

        Opportunity opp = opportunityOf(lead("Opp Employee Co", a), aT);
        String url = "/api/opportunities/" + opp.getId() + "/assigned-employee";

        assertThat(status("PUT", url, aT, assignTo(b))).isEqualTo(403);
        assertThat(status("PUT", url, bT, assignTo(b))).isEqualTo(403);
        assertThat(ownerOf(opp)).isEqualTo(a.getId());

        // the Customer organisation name stays Admin-only for a Manager
        String rename = "{\"title\":\"T\",\"productValue\":1000,\"expectedClosingDate\":\""
                + BusinessClock.today().plusDays(20)
                + "\",\"salesStage\":\"IN PROGRESS\",\"leadValidity\":\"VALID\",\"companyName\":\"Renamed Co\"}";
        assertThat(status("PUT", "/api/opportunities/" + opp.getId(), mT, rename)).isEqualTo(403);
    }

    @Test
    void reassigningAnOpportunity_keepsFollowUpsWhereTheyWere_andAdminStillAssignsAnywhere() throws Exception {

        Lead lead = lead("Opp Followup Co", a);
        Opportunity opp = opportunityOf(lead, aT);
        long followUpsBefore = followUpRepository.findAll().stream()
                .filter(f -> f.getLead() != null && f.getLead().getId().equals(lead.getId())
                        && f.getEmployee().getId().equals(a.getId())).count();

        assertThat(status("PUT", "/api/opportunities/" + opp.getId() + "/assigned-employee", mT, assignTo(b))).isEqualTo(200);
        assertThat(status("PUT", "/api/opportunities/" + opp.getId() + "/assigned-employee", adminT, assignTo(d))).isEqualTo(200);

        em.flush();
        em.clear();
        long followUpsAfter = followUpRepository.findAll().stream()
                .filter(f -> f.getLead() != null && f.getLead().getId().equals(lead.getId())
                        && f.getEmployee().getId().equals(a.getId())).count();
        assertThat(followUpsAfter).isEqualTo(followUpsBefore).isPositive();
        assertThat(ownerOf(opp)).isEqualTo(d.getId());
    }
}
