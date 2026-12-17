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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * GET /api/whatsapp-messages/followups and its lookup: the follow-ups for the
 * "Follow-up Reminders from CRM" tab. Read-only; needs WHATSAPP_SEND and
 * FOLLOWUP_VIEW; shows the NARROWER of the two scopes and never more than the
 * Follow-ups page itself.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class WhatsAppMessagesFollowUpApiTest {

    private static final String LIST = "/api/whatsapp-messages/followups";
    private static final String LOOKUP = "/api/whatsapp-messages/followups/lookup";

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
    @Autowired private FollowUpRepository followUpRepository;
    @Autowired private ActivityTypeRepository activityTypeRepository;

    private Employee sender;
    private Employee teammate;
    private Employee stranger;
    private String senderToken;        // WHATSAPP_SEND OWN + FOLLOWUP_VIEW OWN
    private String managerToken;       // WHATSAPP_SEND TEAM + FOLLOWUP_VIEW TEAM, sender reports to them
    private String viewAllSendOwnToken; // FOLLOWUP_VIEW ALL but WHATSAPP_SEND OWN
    private String sendOnlyToken;      // WHATSAPP_SEND but no FOLLOWUP_VIEW
    private String viewOnlyToken;      // FOLLOWUP_VIEW but no WHATSAPP_SEND
    private Industry industry;
    private LeadSourceMaster leadSource;
    private ActivityType call;

    private FollowUp pendingOnOpportunity;
    private FollowUp pendingNoPhone;
    private FollowUp completed;
    private FollowUp leadOnly;
    private FollowUp strangers;

    @BeforeEach
    void setUp() {

        Role senderRole = role("FU_SENDER_TEST", 10);
        Role managerRole = role("FU_MANAGER_TEST", 20);
        Role viewAllRole = role("FU_VIEWALL_TEST", 21);
        Role sendOnlyRole = role("FU_SENDONLY_TEST", 11);
        Role viewOnlyRole = role("FU_VIEWONLY_TEST", 12);
        Role plain = role("FU_PLAIN_TEST", 9);

        grant(senderRole, "WHATSAPP_SEND", Scope.OWN);
        grant(senderRole, "FOLLOWUP_VIEW", Scope.OWN);
        grant(managerRole, "WHATSAPP_SEND", Scope.TEAM);
        grant(managerRole, "FOLLOWUP_VIEW", Scope.TEAM);
        grant(viewAllRole, "WHATSAPP_SEND", Scope.OWN);
        grant(viewAllRole, "FOLLOWUP_VIEW", Scope.ALL);
        grant(sendOnlyRole, "WHATSAPP_SEND", Scope.ALL);
        grant(viewOnlyRole, "FOLLOWUP_VIEW", Scope.ALL);

        Employee manager = employee("Manager", "fu-manager@test.com", "9330000001", managerRole, null);
        sender = employee("Sender", "fu-sender@test.com", "9330000002", senderRole, manager);
        teammate = employee("Teammate", "fu-team@test.com", "9330000003", plain, null);
        stranger = employee("Stranger", "fu-stranger@test.com", "9330000004", plain, null);
        Employee viewAll = employee("ViewAll", "fu-viewall@test.com", "9330000005", viewAllRole, null);

        senderToken = token(sender);
        managerToken = token(manager);
        viewAllSendOwnToken = token(viewAll);
        sendOnlyToken = token(employee("SendOnly", "fu-sendonly@test.com", "9330000006", sendOnlyRole, null));
        viewOnlyToken = token(employee("ViewOnly", "fu-viewonly@test.com", "9330000007", viewOnlyRole, null));

        // teammate reports to the manager too, so TEAM scope covers both
        teammate.setManager(manager);
        employeeRepository.save(teammate);

        industry = industryRepository.save(Industry.builder().name("FU Industry").build());
        leadSource = leadSourceMasterRepository.save(LeadSourceMaster.builder().name("FU Source").build());
        call = activityTypeRepository.save(ActivityType.builder().name("FU Call").build());

        Lead acme = lead(sender, "Acme Pharma Pvt Ltd", "Lead Person", "1112223334");
        Opportunity oppAcme = opportunity(sender, acme, "6kva online ups", "Ravi Kumar", "98765 43210");
        pendingOnOpportunity = followUp(null, oppAcme, FollowUpStatus.PENDING, "Send revised quote", 1);
        completed = followUp(null, oppAcme, FollowUpStatus.COMPLETED, "Brochure shared", 2);

        Lead noPhoneLead = lead(sender, "Beta Foods", "Sunita", null);
        Opportunity oppBeta = opportunity(sender, noPhoneLead, "stabilizer", "Sunita", null);
        pendingNoPhone = followUp(null, oppBeta, FollowUpStatus.PENDING, "Ask for site visit date", 3);

        Lead gamma = lead(sender, "Gamma Steel", "Gopal", "+91 98111-11111");
        leadOnly = followUp(gamma, null, FollowUpStatus.PENDING, null, 4);

        Lead other = lead(stranger, "Delta Mills", "Dev", "9822222222");
        strangers = followUp(other, null, FollowUpStatus.PENDING, "Delta follow-up", 5);

        // the teammate's, for the manager's TEAM scope
        followUp(lead(teammate, "Epsilon Labs", "Esha", "9833333333"), null, FollowUpStatus.PENDING, null, 6);
    }

    // ------------------------------------------------------------ list

    @Test
    void list_returnsEveryStatusByDefault_withMappedFields_andNeverTheEntity() throws Exception {

        mockMvc.perform(get(LIST).header("Authorization", senderToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(4))
                .andExpect(jsonPath("$.content[?(@.id==" + pendingOnOpportunity.getId() + ")].companyName").value("Acme Pharma Pvt Ltd"))
                .andExpect(jsonPath("$.content[?(@.id==" + pendingOnOpportunity.getId() + ")].contactName").value("Ravi Kumar"))
                .andExpect(jsonPath("$.content[?(@.id==" + pendingOnOpportunity.getId() + ")].contactPhone").value("98765 43210"))
                .andExpect(jsonPath("$.content[?(@.id==" + pendingOnOpportunity.getId() + ")].status").value("PENDING"))
                .andExpect(jsonPath("$.content[?(@.id==" + pendingOnOpportunity.getId() + ")].opportunityTitle").value("6kva online ups"))
                .andExpect(jsonPath("$.content[?(@.id==" + pendingOnOpportunity.getId() + ")].remarks").value("Send revised quote"))
                .andExpect(jsonPath("$.content[?(@.id==" + pendingOnOpportunity.getId() + ")].eligible").value(true))
                .andExpect(jsonPath("$.content[?(@.id==" + completed.getId() + ")].status").value("COMPLETED"))
                // a limited projection: none of the entity's graph
                .andExpect(jsonPath("$.content[0].lead").doesNotExist())
                .andExpect(jsonPath("$.content[0].employee").doesNotExist())
                .andExpect(jsonPath("$.content[0].related").doesNotExist());
    }

    @Test
    void list_allFourStatusesAppear_andOnlyPendingIsEligible() throws Exception {

        // every status, whatever the status is: visible, but only PENDING is sendable
        FollowUp missed = followUp(leadOf(pendingOnOpportunity), null, FollowUpStatus.MISSED, "x", 7);
        FollowUp cancelled = followUp(leadOf(pendingOnOpportunity), null, FollowUpStatus.CANCELLED, "y", 8);

        mockMvc.perform(get(LIST).header("Authorization", senderToken))
                .andExpect(jsonPath("$.totalElements").value(6))
                .andExpect(jsonPath("$.content[?(@.id==" + completed.getId() + ")].eligible").value(false))
                .andExpect(jsonPath("$.content[?(@.id==" + completed.getId() + ")].ineligibleReason")
                        .value("Follow-up is completed - only pending follow-ups can be sent a reminder"))
                .andExpect(jsonPath("$.content[?(@.id==" + missed.getId() + ")].status").value("MISSED"))
                .andExpect(jsonPath("$.content[?(@.id==" + missed.getId() + ")].eligible").value(false))
                .andExpect(jsonPath("$.content[?(@.id==" + cancelled.getId() + ")].status").value("CANCELLED"))
                .andExpect(jsonPath("$.content[?(@.id==" + cancelled.getId() + ")].eligible").value(false))
                .andExpect(jsonPath("$.content[?(@.id==" + pendingOnOpportunity.getId() + ")].eligible").value(true));
    }

    @Test
    void list_statusFilter_narrowsEachStatus_andChangesNothing() throws Exception {

        FollowUp missed = followUp(leadOf(pendingOnOpportunity), null, FollowUpStatus.MISSED, "x", 7);

        mockMvc.perform(get(LIST).param("status", "PENDING").header("Authorization", senderToken))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content[?(@.status!='PENDING')]").isEmpty());
        mockMvc.perform(get(LIST).param("status", "COMPLETED").header("Authorization", senderToken))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(completed.getId()));
        mockMvc.perform(get(LIST).param("status", "MISSED").header("Authorization", senderToken))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(missed.getId()));
        mockMvc.perform(get(LIST).param("status", "CANCELLED").header("Authorization", senderToken))
                .andExpect(jsonPath("$.totalElements").value(0));
        // no status = All statuses again
        mockMvc.perform(get(LIST).header("Authorization", senderToken))
                .andExpect(jsonPath("$.totalElements").value(5)); // 4 + the MISSED one added above
        mockMvc.perform(get(LIST).param("status", "BOGUS").header("Authorization", senderToken))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get(LIST).param("dueFrom", "31/12/2026").header("Authorization", senderToken))
                .andExpect(status().isBadRequest());

        org.junit.jupiter.api.Assertions.assertEquals(FollowUpStatus.COMPLETED,
                followUpRepository.findById(completed.getId()).orElseThrow().getStatus());
    }

    @Test
    void list_statusCombinesWithSearch() throws Exception {

        // "acme" matches the pending and the completed follow-up of Acme
        mockMvc.perform(get(LIST).param("search", "acme").header("Authorization", senderToken))
                .andExpect(jsonPath("$.totalElements").value(2));
        mockMvc.perform(get(LIST).param("search", "acme").param("status", "COMPLETED").header("Authorization", senderToken))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(completed.getId()));
        mockMvc.perform(get(LIST).param("search", "9876543210").param("status", "PENDING").header("Authorization", senderToken))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(pendingOnOpportunity.getId()));
        mockMvc.perform(get(LIST).param("search", "gamma").param("status", "COMPLETED").header("Authorization", senderToken))
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void list_dueDateRange_isInclusiveOfBothDays_andValidated() throws Exception {

        // fixtures are due today+1 .. today+6
        java.time.LocalDate today = java.time.LocalDate.now();

        mockMvc.perform(get(LIST).param("dueFrom", today.plusDays(1).toString()).param("dueTo", today.plusDays(2).toString())
                        .header("Authorization", senderToken))
                .andExpect(jsonPath("$.totalElements").value(2)); // days +1 and +2 (own: pending, completed)
        mockMvc.perform(get(LIST).param("dueFrom", today.plusDays(3).toString()).param("dueTo", today.plusDays(3).toString())
                        .header("Authorization", senderToken))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(pendingNoPhone.getId()));
        mockMvc.perform(get(LIST).param("dueFrom", today.plusDays(4).toString()).param("status", "PENDING")
                        .header("Authorization", senderToken))
                .andExpect(jsonPath("$.totalElements").value(1));
        mockMvc.perform(get(LIST).param("dueTo", today.toString()).header("Authorization", senderToken))
                .andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(get(LIST).param("dueFrom", today.plusDays(5).toString()).param("dueTo", today.toString())
                        .header("Authorization", senderToken))
                .andExpect(status().isBadRequest());
    }

    @Test
    void list_orderIsMostRecentFirst_exceptPendingWhichIsOverdueFirst() throws Exception {

        mockMvc.perform(get(LIST).header("Authorization", senderToken))
                .andExpect(jsonPath("$.content[0].id").value(leadOnly.getId()))
                .andExpect(jsonPath("$.content[1].id").value(pendingNoPhone.getId()))
                .andExpect(jsonPath("$.content[2].id").value(completed.getId()))
                .andExpect(jsonPath("$.content[3].id").value(pendingOnOpportunity.getId()));
        mockMvc.perform(get(LIST).param("status", "PENDING").header("Authorization", senderToken))
                .andExpect(jsonPath("$.content[0].id").value(pendingOnOpportunity.getId()));
    }

    @Test
    void list_missingPhone_isIneligible_notInventedFromAnotherRecord() throws Exception {

        mockMvc.perform(get(LIST).header("Authorization", senderToken))
                .andExpect(jsonPath("$.content[?(@.id==" + pendingNoPhone.getId() + ")].eligible").value(false))
                .andExpect(jsonPath("$.content[?(@.id==" + pendingNoPhone.getId() + ")].contactPhone").value(
                        org.hamcrest.Matchers.contains((Object) null)))
                .andExpect(jsonPath("$.content[?(@.id==" + pendingNoPhone.getId() + ")].ineligibleReason")
                        .value("No phone number on the contact"));
    }

    @Test
    void list_leadOnlyFollowUp_usesTheLeadsContact_andNullRemarksStayNull() throws Exception {

        mockMvc.perform(get(LIST).header("Authorization", senderToken))
                .andExpect(jsonPath("$.content[?(@.id==" + leadOnly.getId() + ")].companyName").value("Gamma Steel"))
                .andExpect(jsonPath("$.content[?(@.id==" + leadOnly.getId() + ")].contactName").value("Gopal"))
                .andExpect(jsonPath("$.content[?(@.id==" + leadOnly.getId() + ")].contactPhone").value("+91 98111-11111"))
                .andExpect(jsonPath("$.content[?(@.id==" + leadOnly.getId() + ")].remarks")
                        .value(org.hamcrest.Matchers.contains((Object) null)))
                .andExpect(jsonPath("$.content[?(@.id==" + leadOnly.getId() + ")].opportunityTitle")
                        .value(org.hamcrest.Matchers.contains((Object) null)));
    }

    @Test
    void list_search_matchesCompanyContactRemarksAndTitle() throws Exception {

        // company, contact and Opportunity title match the pending AND the completed follow-up of Acme
        for (String term : new String[]{"acme", "ravi", "6KVA"}) {
            mockMvc.perform(get(LIST).param("search", term).header("Authorization", senderToken))
                    .andExpect(jsonPath("$.totalElements").value(2));
        }
        // remarks are specific to one follow-up
        mockMvc.perform(get(LIST).param("search", "revised quote").header("Authorization", senderToken))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(pendingOnOpportunity.getId()));
    }

    @Test
    void list_search_phoneIsNormalised_whateverTheFormattingOfEitherSide() throws Exception {

        // stored "98765 43210"
        for (String term : new String[]{"9876543210", "98765-43210", "+91 98765 43210", "(98765) 43210"}) {
            mockMvc.perform(get(LIST).param("search", term).param("status", "PENDING").header("Authorization", senderToken))
                    .andExpect(jsonPath("$.totalElements").value(1))
                    .andExpect(jsonPath("$.content[0].id").value(pendingOnOpportunity.getId()));
        }

        // stored "+91 98111-11111" on a lead
        mockMvc.perform(get(LIST).param("search", "9811111111").header("Authorization", senderToken))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(leadOnly.getId()));
    }

    @Test
    void list_search_treatsLikeWildcardsAsText_andRejectsAnOverlongTerm() throws Exception {

        mockMvc.perform(get(LIST).param("search", "%").header("Authorization", senderToken))
                .andExpect(jsonPath("$.totalElements").value(0));

        mockMvc.perform(get(LIST).param("search", "x".repeat(101)).header("Authorization", senderToken))
                .andExpect(status().isBadRequest());
    }

    @Test
    void list_pagesWithoutTruncating() throws Exception {

        mockMvc.perform(get(LIST).param("size", "2").param("page", "0").header("Authorization", senderToken))
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.totalElements").value(4))
                .andExpect(jsonPath("$.totalPages").value(2));

        mockMvc.perform(get(LIST).param("size", "2").param("page", "1").header("Authorization", senderToken))
                .andExpect(jsonPath("$.content.length()").value(2));
    }

    // ------------------------------------------------------------ authorization

    @Test
    void ownScope_neverShowsOtherEmployeesFollowUps() throws Exception {

        mockMvc.perform(get(LIST).header("Authorization", senderToken))
                .andExpect(jsonPath("$.content[?(@.id==" + strangers.getId() + ")]").isEmpty());

        mockMvc.perform(get(LIST).param("search", "delta").header("Authorization", senderToken))
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void teamScope_includesDirectReports_butNotStrangers() throws Exception {

        mockMvc.perform(get(LIST).header("Authorization", managerToken))
                .andExpect(jsonPath("$.totalElements").value(5))
                .andExpect(jsonPath("$.content[?(@.id==" + strangers.getId() + ")]").isEmpty());
    }

    @Test
    void theNarrowerOfTheTwoScopesWins() throws Exception {

        // FOLLOWUP_VIEW is ALL but WHATSAPP_SEND is OWN: this user owns nothing, so sees nothing
        mockMvc.perform(get(LIST).header("Authorization", viewAllSendOwnToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void needsBothPermissions() throws Exception {

        mockMvc.perform(get(LIST).header("Authorization", sendOnlyToken)).andExpect(status().isForbidden());
        mockMvc.perform(get(LIST).header("Authorization", viewOnlyToken)).andExpect(status().isForbidden());

        mockMvc.perform(post(LOOKUP).header("Authorization", sendOnlyToken).contentType("application/json")
                        .content("{\"ids\":[" + pendingOnOpportunity.getId() + "]}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(LOOKUP).header("Authorization", viewOnlyToken).contentType("application/json")
                        .content("{\"ids\":[" + pendingOnOpportunity.getId() + "]}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void anonymousIsRefused() throws Exception {
        mockMvc.perform(get(LIST)).andExpect(status().is4xxClientError());
    }

    // ------------------------------------------------------------ lookup

    @Test
    void lookup_returnsCurrentState_inOrder_andTheStatusNowHeld() throws Exception {

        mockMvc.perform(post(LOOKUP).header("Authorization", senderToken).contentType("application/json")
                        .content("{\"ids\":[" + completed.getId() + "," + pendingOnOpportunity.getId() + "]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].id").value(completed.getId()))
                .andExpect(jsonPath("$.content[0].eligible").value(false))
                .andExpect(jsonPath("$.content[1].id").value(pendingOnOpportunity.getId()))
                .andExpect(jsonPath("$.content[1].eligible").value(true))
                .andExpect(jsonPath("$.missingIds.length()").value(0));
    }

    @Test
    void lookup_otherEmployeesAndUnknownIds_comeBackAsMissing_withoutSayingWhich() throws Exception {

        mockMvc.perform(post(LOOKUP).header("Authorization", senderToken).contentType("application/json")
                        .content("{\"ids\":[" + pendingOnOpportunity.getId() + "," + strangers.getId() + ",999999]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id").value(pendingOnOpportunity.getId()))
                .andExpect(jsonPath("$.missingIds.length()").value(2))
                .andExpect(jsonPath("$.missingIds[0]").value(strangers.getId()))
                .andExpect(jsonPath("$.missingIds[1]").value(999999));
    }

    @Test
    void lookup_validatesTheRequest() throws Exception {

        mockMvc.perform(post(LOOKUP).header("Authorization", senderToken).contentType("application/json")
                        .content("{\"ids\":[]}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post(LOOKUP).header("Authorization", senderToken).contentType("application/json")
                        .content("{\"ids\":[0]}"))
                .andExpect(status().isBadRequest());

        ArrayList<Long> tooMany = new ArrayList<>();
        for (long i = 1; i <= 201; i++) tooMany.add(i);

        mockMvc.perform(post(LOOKUP).header("Authorization", senderToken).contentType("application/json")
                        .content("{\"ids\":" + tooMany + "}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void endpoints_changeNothing() throws Exception {

        long before = followUpRepository.count();
        mockMvc.perform(get(LIST).header("Authorization", senderToken)).andExpect(status().isOk());
        mockMvc.perform(post(LOOKUP).header("Authorization", senderToken).contentType("application/json")
                .content("{\"ids\":[" + pendingOnOpportunity.getId() + "]}")).andExpect(status().isOk());
        org.junit.jupiter.api.Assertions.assertEquals(before, followUpRepository.count());
        org.junit.jupiter.api.Assertions.assertEquals(FollowUpStatus.PENDING,
                followUpRepository.findById(pendingOnOpportunity.getId()).orElseThrow().getStatus());
    }

    // ------------------------------------------------------------ helpers

    private Role role(String name, int rank) {
        return roleRepository.findAll().stream().filter(r -> name.equals(r.getName())).findFirst()
                .orElseGet(() -> roleRepository.save(Role.builder().name(name).rank(rank).build()));
    }

    private void grant(Role role, String code, Scope scope) {

        Permission p = permissionRepository.findAll().stream().filter(x -> code.equals(x.getCode())).findFirst()
                .orElseGet(() -> permissionRepository.save(Permission.builder().code(code).build()));

        rolePermissionRepository.save(RolePermission.builder().role(role).permission(p).scope(scope).build());
    }

    private Employee employee(String name, String email, String phone, Role role, Employee manager) {
        return employeeRepository.save(Employee.builder()
                .name(name).email(email).phone(phone).password("x").role(role).manager(manager).build());
    }

    private String token(Employee e) {
        return "Bearer " + jwtService.generateToken(new UserPrincipal(e));
    }

    private Lead lead(Employee owner, String company, String contact, String phone) {
        return leadRepository.save(Lead.builder()
                .companyName(company).contactPerson(contact).phone(phone)
                .city("Hyderabad").state("TS").industry(industry).leadSource(leadSource)
                .leadStatus(LeadStatus.VALID).leadValidity(LeadValidity.VALID)
                .assignedEmployee(owner).build());
    }

    private Opportunity opportunity(Employee owner, Lead lead, String title, String contact, String phone) {
        return opportunityRepository.saveAndFlush(Opportunity.builder()
                .title(title).lead(lead).assignedEmployee(owner)
                .contactPerson(contact).contactPhone(phone).build());
    }

    private Lead leadOf(FollowUp f) {
        return f.getOpportunity().getLead();
    }

    private FollowUp followUp(Lead lead, Opportunity opportunity, FollowUpStatus status, String remarks, int daysAhead) {
        return followUpRepository.saveAndFlush(FollowUp.builder()
                .lead(lead).opportunity(opportunity).employee(sender).activityType(call)
                .status(status).remarks(remarks)
                .scheduledDate(LocalDateTime.now().plusDays(daysAhead)).build());
    }
}
