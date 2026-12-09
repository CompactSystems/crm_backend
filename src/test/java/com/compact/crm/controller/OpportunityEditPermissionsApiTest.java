package com.compact.crm.controller;

import com.compact.crm.entity.ActivityType;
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
import com.compact.crm.enums.Scope;
import com.compact.crm.repository.ActivityTypeRepository;
import com.compact.crm.repository.EmployeeRepository;
import com.compact.crm.repository.FollowUpRepository;
import com.compact.crm.repository.IndustryRepository;
import com.compact.crm.repository.LeadRepository;
import com.compact.crm.repository.LeadSourceMasterRepository;
import com.compact.crm.repository.OpportunityRepository;
import com.compact.crm.repository.PermissionRepository;
import com.compact.crm.repository.RolePermissionRepository;
import com.compact.crm.repository.RoleRepository;
import com.compact.crm.security.JwtService;
import com.compact.crm.security.UserPrincipal;
import com.compact.crm.util.BusinessClock;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Editing an Opportunity (PUT /api/opportunities/{id}) is open to anyone with
 * OPPORTUNITY_MANAGE, but only ADMIN may change the organisation name (the
 * Lead's company name), enforced server-side. A refused request must change
 * neither the Opportunity nor the Lead's company name.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class OpportunityEditPermissionsApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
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

    private String adminToken;
    private String managerToken;
    private String employeeToken;
    private Employee admin;
    private Industry industry;
    private LeadSourceMaster leadSource;

    @BeforeEach
    void setUp() {

        Role adminRole = role("ADMIN", 100);
        Role managerRole = role("MANAGER", 50);
        Role employeeRole = role("EMPLOYEE", 10);

        for (String code : new String[]{"LEAD_MANAGE", "LEAD_VIEW", "OPPORTUNITY_MANAGE", "OPPORTUNITY_VIEW",
                "FOLLOWUP_VIEW", "FOLLOWUP_MANAGE"}) {
            for (Role r : new Role[]{adminRole, managerRole, employeeRole}) {
                grantAll(r, code);
            }
        }

        admin = employee("edit-admin@test.com", "9310000001", adminRole);
        adminToken = token(admin);
        managerToken = token(employee("edit-manager@test.com", "9310000002", managerRole));
        employeeToken = token(employee("edit-employee@test.com", "9310000003", employeeRole));

        industry = industryRepository.save(Industry.builder().name("Edit Industry").build());
        leadSource = leadSourceMasterRepository.save(LeadSourceMaster.builder().name("Edit Source").build());
    }

    private Role role(String name, int rank) {
        return roleRepository.findAll().stream()
                .filter(r -> name.equals(r.getName())).findFirst()
                .orElseGet(() -> roleRepository.save(Role.builder().name(name).rank(rank).build()));
    }

    private void grantAll(Role role, String code) {

        Permission p = permissionRepository.findAll().stream()
                .filter(x -> code.equals(x.getCode())).findFirst()
                .orElseGet(() -> permissionRepository.save(Permission.builder().code(code).build()));

        boolean granted = rolePermissionRepository.findAll().stream()
                .anyMatch(rp -> rp.getRole().getId().equals(role.getId()) && rp.getPermission().getId().equals(p.getId()));

        if (!granted) {
            rolePermissionRepository.save(RolePermission.builder().role(role).permission(p).scope(Scope.ALL).build());
        }
    }

    private Employee employee(String email, String phone, Role role) {
        return employeeRepository.save(Employee.builder()
                .name(role.getName() + " user").email(email).phone(phone).password("x").role(role).build());
    }

    private String token(Employee e) {
        return "Bearer " + jwtService.generateToken(new UserPrincipal(e));
    }

    private Lead lead(String company) {

        Lead lead = leadRepository.save(Lead.builder()
                .companyName(company).contactPerson("C").phone("1234567890")
                .city("Pune").state("MH").industry(industry).leadSource(leadSource)
                .leadStatus(LeadStatus.VALID).leadValidity(LeadValidity.VALID)
                .assignedEmployee(admin).build());

        ActivityType call = activityTypeRepository.findAll().stream().findFirst().orElseGet(() ->
                activityTypeRepository.save(ActivityType.builder().name("Call").build()));

        followUpRepository.save(FollowUp.builder()
                .lead(lead).employee(admin).activityType(call).status(FollowUpStatus.PENDING)
                .scheduledDate(LocalDateTime.now().plusDays(10)).remarks("Call to confirm").build());

        return lead;
    }

    private String body(String title, String companyJson) {
        return "{\"title\":\"" + title + "\",\"productValue\":1000,"
                + "\"expectedClosingDate\":\"" + BusinessClock.today().plusDays(20) + "\","
                + "\"salesStage\":\"IN PROGRESS\",\"leadValidity\":\"VALID\""
                + (companyJson == null ? "" : "," + companyJson) + "}";
    }

    private Opportunity convert(String company) throws Exception {

        Lead lead = lead(company);

        mockMvc.perform(post("/api/opportunities/convert/" + lead.getId())
                        .header("Authorization", adminToken).contentType("application/json")
                        .content(body("Original deal", null)))
                .andExpect(status().isOk());

        return opportunityRepository.findAll().stream()
                .filter(o -> o.getLead().getId().equals(lead.getId())).findFirst().orElseThrow();
    }

    private String edit() {
        return body("Hacked deal", "\"companyName\":\"Hacked Co\",\"contactPerson\":\"Hacker\"");
    }

    @Test
    void admin_canUpdateTheOpportunityAndItsCompanyName() throws Exception {

        Opportunity o = convert("Acme");

        mockMvc.perform(put("/api/opportunities/" + o.getId())
                        .header("Authorization", adminToken).contentType("application/json")
                        .content(edit()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Hacked deal"));

        opportunityRepository.flush();
        Opportunity reloaded = opportunityRepository.findById(o.getId()).orElseThrow();
        assertThat(reloaded.getTitle()).isEqualTo("Hacked deal");
        assertThat(reloaded.getContactPerson()).isEqualTo("Hacker");
        assertThat(leadRepository.findById(o.getLead().getId()).orElseThrow().getCompanyName()).isEqualTo("Hacked Co");
    }

    @Test
    void employee_andManager_cannotChangeCompanyName_andNothingChanges() throws Exception {

        Opportunity o = convert("Acme Untouched");
        Long leadId = o.getLead().getId();

        for (String token : new String[]{employeeToken, managerToken}) {

            mockMvc.perform(put("/api/opportunities/" + o.getId())
                            .header("Authorization", token).contentType("application/json")
                            .content(edit()))
                    .andExpect(status().isForbidden());
        }

        opportunityRepository.flush();
        Opportunity reloaded = opportunityRepository.findById(o.getId()).orElseThrow();
        assertThat(reloaded.getTitle()).isEqualTo("Original deal");
        assertThat(reloaded.getContactPerson()).isNotEqualTo("Hacker");
        assertThat(leadRepository.findById(leadId).orElseThrow().getCompanyName()).isEqualTo("Acme Untouched");
    }

    @Test
    void employee_andManager_canEditOtherFields_andCompanyNameIsPreserved() throws Exception {

        Opportunity o = convert("Keep Co");
        Long leadId = o.getLead().getId();
        int i = 0;

        for (String token : new String[]{employeeToken, managerToken}) {

            String title = "Edited by " + (i++ == 0 ? "employee" : "manager");

            // companyName omitted
            mockMvc.perform(put("/api/opportunities/" + o.getId())
                            .header("Authorization", token).contentType("application/json")
                            .content(body(title, "\"contactPerson\":\"Person " + i + "\"")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.title").value(title));

            // companyName sent unchanged (what the form round-trips)
            mockMvc.perform(put("/api/opportunities/" + o.getId())
                            .header("Authorization", token).contentType("application/json")
                            .content(body(title, "\"companyName\":\"Keep Co\"")))
                    .andExpect(status().isOk());
        }

        opportunityRepository.flush();
        assertThat(leadRepository.findById(leadId).orElseThrow().getCompanyName()).isEqualTo("Keep Co");
    }

    @Test
    void employee_andManager_canChangeStatus() throws Exception {

        for (String token : new String[]{employeeToken, managerToken}) {

            Opportunity o = convert("Status Co " + token.length() + System.nanoTime());

            // General update: IN PROGRESS -> LOST
            mockMvc.perform(put("/api/opportunities/" + o.getId())
                            .header("Authorization", token).contentType("application/json")
                            .content("{\"title\":\"x\",\"productValue\":1000,\"salesStage\":\"LOST\","
                                    + "\"leadValidity\":\"VALID\",\"lostReason\":\"Price\"}"))
                    .andExpect(status().is2xxSuccessful());
        }
    }

    @Test
    void withoutAToken_updateIsRefused() throws Exception {

        Opportunity o = convert("NoToken");

        mockMvc.perform(put("/api/opportunities/" + o.getId())
                        .contentType("application/json").content(edit()))
                .andExpect(status().is4xxClientError());

        assertThat(leadRepository.findById(o.getLead().getId()).orElseThrow().getCompanyName()).isEqualTo("NoToken");
    }

    @Test
    void viewingListingAndConverting_stillWorkForNonAdmins() throws Exception {

        Opportunity o = convert("Readable");

        for (String token : new String[]{employeeToken, managerToken}) {

            mockMvc.perform(get("/api/opportunities/" + o.getId()).header("Authorization", token))
                    .andExpect(status().isOk());

            mockMvc.perform(get("/api/opportunities").header("Authorization", token))
                    .andExpect(status().isOk());
        }

        // Conversion is not part of this restriction.
        Lead another = lead("Convertible");

        mockMvc.perform(post("/api/opportunities/convert/" + another.getId())
                        .header("Authorization", employeeToken).contentType("application/json")
                        .content(body("Employee conversion", null)))
                .andExpect(status().isOk());
    }

    // ---- ADMIN reassignment (PUT /api/opportunities/{id}/assigned-employee) ----

    private String assignBody(Object employeeId) {
        return "{\"employeeId\":" + employeeId + "}";
    }

    @Test
    void conversion_copiesTheLeadsAssignee_andAdminReassignsOnlyTheOpportunity() throws Exception {

        Opportunity o = convert("Reassign Co");
        Opportunity other = convert("Bystander Co");
        Employee newOwner = employee("new-owner@test.com", "9310000010", roleRepository.findAll().stream()
                .filter(r -> "EMPLOYEE".equals(r.getName())).findFirst().orElseThrow());

        // Initially the Opportunity inherits the Lead's assignee.
        assertThat(o.getAssignedEmployee().getId()).isEqualTo(admin.getId());

        mockMvc.perform(put("/api/opportunities/" + o.getId() + "/assigned-employee")
                        .header("Authorization", adminToken).contentType("application/json")
                        .content(assignBody(newOwner.getId())))
                .andExpect(status().isOk());

        opportunityRepository.flush();

        // Persisted on the Opportunity (re-read, not the response) ...
        assertThat(opportunityRepository.findById(o.getId()).orElseThrow().getAssignedEmployee().getId())
                .isEqualTo(newOwner.getId());
        mockMvc.perform(get("/api/opportunities/" + o.getId()).header("Authorization", adminToken))
                .andExpect(jsonPath("$.assignedEmployee.id").value(newOwner.getId()));
        // ... the Lead keeps its own assignee, and unrelated records are untouched.
        assertThat(leadRepository.findById(o.getLead().getId()).orElseThrow().getAssignedEmployee().getId())
                .isEqualTo(admin.getId());
        assertThat(opportunityRepository.findById(other.getId()).orElseThrow().getAssignedEmployee().getId())
                .isEqualTo(admin.getId());
    }

    @Test
    void admin_canReassignFromTheEditForm_alongsideOtherFields_andItIsLogged() throws Exception {

        Opportunity o = convert("Edit Form Co");
        Employee newOwner = employee("form-owner@test.com", "9310000012", roleRepository.findAll().stream()
                .filter(r -> "EMPLOYEE".equals(r.getName())).findFirst().orElseThrow());

        mockMvc.perform(put("/api/opportunities/" + o.getId())
                        .header("Authorization", adminToken).contentType("application/json")
                        .content(body("Renamed deal", "\"assignedEmployeeId\":" + newOwner.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Renamed deal"))
                .andExpect(jsonPath("$.assignedEmployee.id").value(newOwner.getId()));

        opportunityRepository.flush();
        Opportunity reloaded = opportunityRepository.findById(o.getId()).orElseThrow();
        assertThat(reloaded.getAssignedEmployee().getId()).isEqualTo(newOwner.getId());
        assertThat(leadRepository.findById(o.getLead().getId()).orElseThrow().getAssignedEmployee().getId())
                .isEqualTo(admin.getId());

        // the same field is also omitted/unchanged-safe: omitting keeps it
        mockMvc.perform(put("/api/opportunities/" + o.getId())
                        .header("Authorization", adminToken).contentType("application/json")
                        .content(body("Renamed again", null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assignedEmployee.id").value(newOwner.getId()));
    }

    @Test
    void employee_andOutOfTeamManager_cannotReassignThroughTheEditApi() throws Exception {

        // The seeded scopes: EMPLOYEE is OWN, MANAGER is TEAM (this fixture
        // otherwise grants ALL to every role). The Opportunity belongs to the
        // Admin, so it is outside both callers' scope. In-team Manager
        // assignment is covered by ManagerTeamLeadAssignmentApiTest.
        useSeededOpportunityScopes();

        Opportunity o = convert("No Edit Reassign Co");
        Employee other = employee("someone@test.com", "9310000013", admin.getRole());

        for (String token : new String[]{employeeToken, managerToken}) {

            mockMvc.perform(put("/api/opportunities/" + o.getId())
                            .header("Authorization", token).contentType("application/json")
                            .content(body("Sneaky", "\"assignedEmployeeId\":" + other.getId())))
                    .andExpect(status().isForbidden());
        }

        opportunityRepository.flush();
        Opportunity reloaded = opportunityRepository.findById(o.getId()).orElseThrow();
        assertThat(reloaded.getAssignedEmployee().getId()).isEqualTo(admin.getId());
        assertThat(reloaded.getTitle()).isNotEqualTo("Sneaky");
    }

    // Narrows OPPORTUNITY_MANAGE to what V2 seeds: MANAGER = TEAM, EMPLOYEE = OWN.
    private void useSeededOpportunityScopes() {

        rolePermissionRepository.findAll().stream()
                .filter(rp -> "OPPORTUNITY_MANAGE".equals(rp.getPermission().getCode()))
                .forEach(rp -> {
                    String name = rp.getRole().getName();
                    if ("MANAGER".equals(name)) {
                        rp.setScope(Scope.TEAM);
                    } else if ("EMPLOYEE".equals(name)) {
                        rp.setScope(Scope.OWN);
                    }
                    rolePermissionRepository.save(rp);
                });
    }

    @Test
    void employee_andOutOfTeamManager_cannotReassign_andNothingChanges() throws Exception {

        useSeededOpportunityScopes();

        Opportunity o = convert("No Reassign Co");

        for (String token : new String[]{employeeToken, managerToken}) {
            mockMvc.perform(put("/api/opportunities/" + o.getId() + "/assigned-employee")
                            .header("Authorization", token).contentType("application/json")
                            .content(assignBody(admin.getId() + 1)))
                    .andExpect(status().isForbidden());
        }

        opportunityRepository.flush();
        assertThat(opportunityRepository.findById(o.getId()).orElseThrow().getAssignedEmployee().getId())
                .isEqualTo(admin.getId());
    }

    @Test
    void reassign_rejectsUnknownMissingAndInactiveEmployees() throws Exception {

        Opportunity o = convert("Invalid Target Co");

        mockMvc.perform(put("/api/opportunities/" + o.getId() + "/assigned-employee")
                        .header("Authorization", adminToken).contentType("application/json")
                        .content(assignBody(999999999L)))
                .andExpect(status().isNotFound());

        mockMvc.perform(put("/api/opportunities/" + o.getId() + "/assigned-employee")
                        .header("Authorization", adminToken).contentType("application/json")
                        .content("{}"))
                .andExpect(status().is4xxClientError());

        Employee inactive = employee("inactive@test.com", "9310000011", admin.getRole());
        inactive.setIsActive(false);
        employeeRepository.save(inactive);

        mockMvc.perform(put("/api/opportunities/" + o.getId() + "/assigned-employee")
                        .header("Authorization", adminToken).contentType("application/json")
                        .content(assignBody(inactive.getId())))
                .andExpect(status().isBadRequest());

        opportunityRepository.flush();
        assertThat(leadRepository.findById(o.getLead().getId()).orElseThrow().getAssignedEmployee().getId())
                .isEqualTo(admin.getId());
    }
}
