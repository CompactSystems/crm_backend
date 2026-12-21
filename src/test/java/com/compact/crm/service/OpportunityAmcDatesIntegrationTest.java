package com.compact.crm.service;

import com.compact.crm.dto.request.LeadRequest;
import com.compact.crm.dto.request.OpportunityRequest;
import com.compact.crm.dto.response.DuplicateLeadsResponse;
import com.compact.crm.dto.search.LeadSearchCriteria;
import com.compact.crm.entity.ActivityLog;
import com.compact.crm.entity.ActivityType;
import com.compact.crm.entity.Employee;
import com.compact.crm.entity.FollowUp;
import com.compact.crm.entity.Industry;
import com.compact.crm.entity.Lead;
import com.compact.crm.entity.LeadSourceMaster;
import com.compact.crm.entity.Permission;
import com.compact.crm.entity.Role;
import com.compact.crm.entity.RolePermission;
import com.compact.crm.enums.ActivityModule;
import com.compact.crm.enums.FollowUpStatus;
import com.compact.crm.enums.LeadStatus;
import com.compact.crm.enums.LeadValidity;
import com.compact.crm.enums.Scope;
import com.compact.crm.repository.ActivityLogRepository;
import com.compact.crm.repository.ActivityTypeRepository;
import com.compact.crm.repository.EmployeeRepository;
import com.compact.crm.repository.FollowUpRepository;
import com.compact.crm.repository.IndustryRepository;
import com.compact.crm.repository.LeadRepository;
import com.compact.crm.repository.LeadSourceMasterRepository;
import com.compact.crm.repository.PermissionRepository;
import com.compact.crm.repository.RolePermissionRepository;
import com.compact.crm.repository.RoleRepository;
import com.compact.crm.security.AccessControlService;
import com.compact.crm.security.CurrentUserService;
import com.compact.crm.util.BusinessClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.compact.crm.security.AccessControlService.FOLLOWUP_VIEW;
import static com.compact.crm.security.AccessControlService.LEAD_MANAGE;
import static com.compact.crm.security.AccessControlService.LEAD_VIEW;
import static com.compact.crm.security.AccessControlService.OPPORTUNITY_MANAGE;
import static com.compact.crm.security.AccessControlService.OPPORTUNITY_VIEW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** AMC From / To dates on Opportunities: own copy, edit, clear, range rule, reminders mapping, Lead untouched. */
@DataJpaTest
@Import({LeadService.class, OpportunityService.class, AmcOpportunityService.class, FollowUpService.class, CustomerService.class, SalesStageService.class,
        ActivityLogService.class, AccessControlService.class, CurrentUserService.class})
class OpportunityAmcDatesIntegrationTest {

    @Autowired private LeadService leadService;
    @Autowired private OpportunityService opportunityService;
    @Autowired private SalesStageService salesStageService;

    @Autowired private LeadRepository leadRepository;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private RoleRepository roleRepository;
    @Autowired private PermissionRepository permissionRepository;
    @Autowired private RolePermissionRepository rolePermissionRepository;
    @Autowired private IndustryRepository industryRepository;
    @Autowired private LeadSourceMasterRepository leadSourceMasterRepository;
    @Autowired private ActivityTypeRepository activityTypeRepository;
    @Autowired private FollowUpRepository followUpRepository;
    @Autowired private ActivityLogRepository activityLogRepository;

    private Employee admin;
    private Employee manager;
    private Employee employee;
    private Employee otherEmployee;
    private Industry industry;
    private LeadSourceMaster source;
    private ActivityType call;

    private final Map<String, Permission> permissions = new HashMap<>();

    @BeforeEach
    void setUp() {

        Role adminRole = roleRepository.save(Role.builder().name("ADMIN").rank(100).build());
        Role managerRole = roleRepository.save(Role.builder().name("MANAGER").rank(50).build());
        Role employeeRole = roleRepository.save(Role.builder().name("EMPLOYEE").rank(10).build());

        for (String code : List.of(LEAD_MANAGE, LEAD_VIEW, OPPORTUNITY_MANAGE, OPPORTUNITY_VIEW, FOLLOWUP_VIEW,
                com.compact.crm.security.AccessControlService.FOLLOWUP_MANAGE)) {
            grant(adminRole, code, Scope.ALL);
            grant(managerRole, code, Scope.TEAM);
            grant(employeeRole, code, Scope.OWN);
        }

        admin = employeeRepository.save(Employee.builder()
                .name("Admin").email("a@t.com").phone("9400000001").password("x").role(adminRole).build());
        manager = employeeRepository.save(Employee.builder()
                .name("Manager").email("m@t.com").phone("9400000002").password("x").role(managerRole).build());
        employee = employeeRepository.save(Employee.builder()
                .name("Employee").email("e@t.com").phone("9400000003").password("x").role(employeeRole)
                .manager(manager).build());
        otherEmployee = employeeRepository.save(Employee.builder()
                .name("Other").email("o@t.com").phone("9400000004").password("x").role(employeeRole).build());

        industry = industryRepository.save(Industry.builder().name("Manufacturing").build());
        source = leadSourceMasterRepository.save(LeadSourceMaster.builder().name("Referral").build());
        call = activityTypeRepository.save(ActivityType.builder().name("Call").build());

        salesStageService.ensureCoreStages();

        authenticateAs(admin);
    }

    private void grant(Role role, String code, Scope scope) {

        Permission p = permissions.computeIfAbsent(
                code, c -> permissionRepository.save(Permission.builder().code(c).build()));

        rolePermissionRepository.save(RolePermission.builder().role(role).permission(p).scope(scope).build());
    }

    private void authenticateAs(Employee actor) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(actor.getEmail(), null, List.of()));
    }

    private LeadRequest request(String company, LeadStatus status, Employee owner) {

        LeadRequest r = new LeadRequest();
        r.setCompanyName(company);
        r.setContactPerson("Contact");
        r.setDesignation("Manager");
        r.setPhone("98765" + String.format("%05d", Math.abs(company.hashCode()) % 100000));
        r.setCity("Pune");
        r.setState("MH");
        r.setIndustryId(industry.getId());
        r.setLeadSourceId(source.getId());
        r.setLeadStatus(status);
        r.setAssignedEmployeeId(owner.getId());
        // A new lead needs at least one Product and one Battery.
        r.setProducts(List.of(new com.compact.crm.dto.request.LeadProductRequest(testProduct().getId(), 1)));
        r.setBatteries(List.of(new com.compact.crm.dto.request.LeadBatteryRequest(testBattery().getId(), 1)));
        return r;
    }

    @Autowired private com.compact.crm.repository.ProductRepository productRepositoryForFixtures;
    @Autowired private com.compact.crm.repository.BatteryRepository batteryRepositoryForFixtures;

    private com.compact.crm.entity.Product testProduct() {
        return productRepositoryForFixtures.findAll().stream()
                .filter(p -> "Fixture Product".equals(p.getName())).findFirst()
                .orElseGet(() -> productRepositoryForFixtures.save(
                        com.compact.crm.entity.Product.builder().name("Fixture Product").build()));
    }

    private com.compact.crm.entity.Battery testBattery() {
        return batteryRepositoryForFixtures.findAll().stream()
                .filter(b -> "Fixture Battery".equals(b.getName())).findFirst()
                .orElseGet(() -> batteryRepositoryForFixtures.save(
                        com.compact.crm.entity.Battery.builder().name("Fixture Battery").build()));
    }

    // A lead as the old code stored it - any status, written directly.
    private Lead stored(String company, LeadStatus status, Employee owner) {

        return leadRepository.save(Lead.builder()
                .companyName(company).contactPerson("C").phone("9" + String.format("%09d", Math.abs(company.hashCode()) % 1000000000))
                .email(company.toLowerCase().replace(" ", "") + "@x.test")
                .city("Pune").state("MH").industry(industry).leadSource(source)
                .leadStatus(status).leadValidity(LeadValidity.VALID).assignedEmployee(owner).build());
    }

    private List<ActivityLog> leadHistory(Long id) {

        return activityLogRepository.findAll().stream()
                .filter(a -> a.getModule() == ActivityModule.LEAD && id.equals(a.getEntityId()))
                .toList();
    }

    private OpportunityRequest oppRequest() {

        OpportunityRequest r = new OpportunityRequest();
        r.setTitle("Deal");
        r.setProductValue(50000.0);
        r.setExpectedClosingDate(BusinessClock.today().plusDays(30));
        r.setSalesStage("IN PROGRESS");
        r.setLeadValidity(LeadValidity.VALID);
        // an active opportunity needs a next action - supplied with the request
        r.setNextActionDescription("Call to discuss the proposal");
        r.setNextFollowUpDate(LocalDateTime.now().plusDays(7));
        r.setNextActionActivityTypeId(call.getId());
        return r;
    }

    private static final LocalDate FROM = LocalDate.of(2026, 4, 1);
    private static final LocalDate TO = LocalDate.of(2027, 3, 31);

    @Autowired private com.compact.crm.repository.OpportunityRepository opportunityRepository;
    @Autowired private AmcOpportunityService amcOpportunityService;

    private Lead leadWithAmc(String company, LocalDate from, LocalDate to) {
        LeadRequest r = request(company, LeadStatus.VALID, admin);
        r.setAmcFromDate(from);
        r.setAmcToDate(to);
        return leadService.createLead(r);
    }

    private com.compact.crm.entity.Opportunity converted(String company) {
        Lead lead = leadWithAmc(company, FROM, TO);
        return opportunityService.convertLeadToOpportunity(lead.getId(), oppRequest());
    }

    private OpportunityRequest edit(LocalDate from, LocalDate to) {
        OpportunityRequest r = oppRequest();
        r.setAmcFromDate(from);
        r.setAmcToDate(to);
        return r;
    }

    @Test
    void conversion_copiesTheLeadDatesToTheOpportunity() {

        Lead lead = leadWithAmc("Convert", FROM, TO);

        var opp = opportunityService.convertLeadToOpportunity(lead.getId(), oppRequest());

        var reloaded = opportunityRepository.findById(opp.getId()).orElseThrow();
        assertThat(reloaded.getAmcFromDate()).isEqualTo(FROM);
        assertThat(reloaded.getAmcToDate()).isEqualTo(TO);
    }

    @Test
    void conversion_ofALeadWithoutDates_leavesThemEmpty() {

        Lead lead = leadService.createLead(request("NoDates", LeadStatus.VALID, admin));

        var opp = opportunityService.convertLeadToOpportunity(lead.getId(), oppRequest());

        assertThat(opp.getAmcFromDate()).isNull();
        assertThat(opp.getAmcToDate()).isNull();
    }

    @Test
    void conversion_canCorrectTheDates_withoutChangingTheLead() {

        Lead lead = leadWithAmc("ConvertEdit", FROM, TO);

        var opp = opportunityService.convertLeadToOpportunity(lead.getId(), edit(FROM.plusMonths(1), TO.plusMonths(1)));
        opportunityRepository.flush();

        var reloaded = opportunityRepository.findById(opp.getId()).orElseThrow();
        assertThat(reloaded.getAmcFromDate()).isEqualTo(FROM.plusMonths(1));
        assertThat(reloaded.getAmcToDate()).isEqualTo(TO.plusMonths(1));
        assertThat(leadRepository.findById(lead.getId()).orElseThrow().getAmcFromDate()).isEqualTo(FROM);
        assertThat(leadRepository.findById(lead.getId()).orElseThrow().getAmcToDate()).isEqualTo(TO);
    }

    @Test
    void conversion_withABackwardsPeriod_isRejected_andNoOpportunityIsCreated() {

        Lead lead = leadWithAmc("ConvertBad", FROM, TO);

        assertThatThrownBy(() -> opportunityService.convertLeadToOpportunity(lead.getId(), edit(TO, FROM)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("AMC To Date cannot be earlier than AMC From Date.");

        assertThat(opportunityRepository.count()).isZero();
    }

    @Test
    void conversion_withExplicitNulls_startsTheOpportunityWithoutDates() {

        Lead lead = leadWithAmc("ConvertClear", FROM, TO);

        var opp = opportunityService.convertLeadToOpportunity(lead.getId(), edit(null, null));

        assertThat(opp.getAmcFromDate()).isNull();
        assertThat(opp.getAmcToDate()).isNull();
        assertThat(leadRepository.findById(lead.getId()).orElseThrow().getAmcFromDate()).isEqualTo(FROM);
    }

    @Test
    void edit_savesBothDates_andTheyReloadFromTheDatabase() {

        var opp = converted("Edit");

        opportunityService.updateOpportunity(opp.getId(), edit(FROM.plusYears(1), TO.plusYears(1)));
        opportunityRepository.flush();

        var reloaded = opportunityService.getOpportunityById(opp.getId());
        assertThat(reloaded.getAmcFromDate()).isEqualTo(FROM.plusYears(1));
        assertThat(reloaded.getAmcToDate()).isEqualTo(TO.plusYears(1));
    }

    @Test
    void edit_neverChangesTheOriginalLead() {

        var opp = converted("LeadSafe");

        opportunityService.updateOpportunity(opp.getId(), edit(FROM.plusYears(3), TO.plusYears(3)));
        opportunityRepository.flush();

        Lead lead = leadRepository.findById(opp.getLead().getId()).orElseThrow();
        assertThat(lead.getAmcFromDate()).isEqualTo(FROM);
        assertThat(lead.getAmcToDate()).isEqualTo(TO);
    }

    @Test
    void editingTheLeadAfterConversion_doesNotChangeTheOpportunity() {

        var opp = converted("OtherWay");

        LeadRequest leadEdit = request("OtherWay", LeadStatus.VALID, admin);
        leadEdit.setAmcFromDate(FROM.plusYears(5));
        leadEdit.setAmcToDate(TO.plusYears(5));
        leadService.updateLead(opp.getLead().getId(), leadEdit);
        opportunityRepository.flush();

        var reloaded = opportunityRepository.findById(opp.getId()).orElseThrow();
        assertThat(reloaded.getAmcFromDate()).isEqualTo(FROM);
        assertThat(reloaded.getAmcToDate()).isEqualTo(TO);
    }

    @Test
    void edit_withoutTheAmcKeys_keepsStoredDates() {

        var opp = converted("Keep");

        // an older client: the AMC setters are never called
        var saved = opportunityService.updateOpportunity(opp.getId(), oppRequest());

        assertThat(saved.getAmcFromDate()).isEqualTo(FROM);
        assertThat(saved.getAmcToDate()).isEqualTo(TO);
    }

    @Test
    void edit_withExplicitNulls_clearsTheDates() {

        var opp = converted("Clear");

        var saved = opportunityService.updateOpportunity(opp.getId(), edit(null, null));

        assertThat(saved.getAmcFromDate()).isNull();
        assertThat(saved.getAmcToDate()).isNull();
        assertThat(leadRepository.findById(opp.getLead().getId()).orElseThrow().getAmcFromDate()).isEqualTo(FROM);
    }

    @Test
    void edit_endBeforeStart_isRejected_andNothingIsSaved() {

        var opp = converted("Backwards");

        assertThatThrownBy(() -> opportunityService.updateOpportunity(opp.getId(), edit(TO, FROM)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("AMC To Date cannot be earlier than AMC From Date.");

        // only the end date sent: checked against the stored start date
        OpportunityRequest onlyTo = oppRequest();
        onlyTo.setAmcToDate(FROM.minusDays(1));
        assertThatThrownBy(() -> opportunityService.updateOpportunity(opp.getId(), onlyTo))
                .isInstanceOf(IllegalArgumentException.class);

        var reloaded = opportunityRepository.findById(opp.getId()).orElseThrow();
        assertThat(reloaded.getAmcFromDate()).isEqualTo(FROM);
        assertThat(reloaded.getAmcToDate()).isEqualTo(TO);
    }

    @Test
    void edit_sameDayPeriodAndSingleDate_areAllowed() {

        var opp = converted("Edges");

        assertThat(opportunityService.updateOpportunity(opp.getId(), edit(FROM, FROM)).getAmcToDate()).isEqualTo(FROM);
        var onlyFrom = opportunityService.updateOpportunity(opp.getId(), edit(FROM, null));
        assertThat(onlyFrom.getAmcFromDate()).isEqualTo(FROM);
        assertThat(onlyFrom.getAmcToDate()).isNull();
    }

    @Test
    void edit_writesAFieldHistoryRowPerChangedDate() {

        var opp = converted("History");

        opportunityService.updateOpportunity(opp.getId(), edit(FROM.plusDays(1), TO));

        var fields = activityLogRepository.findAll().stream()
                .filter(a -> a.getModule() == ActivityModule.OPPORTUNITY && opp.getId().equals(a.getEntityId()))
                .map(ActivityLog::getFieldName).toList();
        assertThat(fields).contains("amcFromDate").doesNotContain("amcToDate");
    }

    @Test
    void amcReminders_readTheOpportunityDates_notTheLeads() {

        grant(admin.getRole(), AccessControlService.WHATSAPP_SEND, Scope.ALL);
        // the reminder list only shows the designated AMC employee's Opportunities
        employee.setName("hyd amc - support");
        employeeRepository.save(employee);
        Lead lead = leadService.createLead(request("Reminder Co", LeadStatus.VALID, employee));
        var opp = opportunityService.convertLeadToOpportunity(lead.getId(), oppRequest());

        opportunityService.updateOpportunity(opp.getId(), edit(FROM, TO));
        opportunityRepository.flush();

        var response = amcOpportunityService.lookup(List.of(opp.getId()));

        assertThat(response.content()).hasSize(1);
        assertThat(response.content().get(0).amcFrom()).isEqualTo(FROM);
        assertThat(response.content().get(0).amcTo()).isEqualTo(TO);

        // corrected on the Opportunity -> the reminder follows, the Lead does not
        opportunityService.updateOpportunity(opp.getId(), edit(FROM.plusYears(1), TO.plusYears(1)));
        opportunityRepository.flush();

        var corrected = amcOpportunityService.lookup(List.of(opp.getId())).content().get(0);
        assertThat(corrected.amcFrom()).isEqualTo(FROM.plusYears(1));
        assertThat(corrected.amcTo()).isEqualTo(TO.plusYears(1));
    }

    @Test
    void jsonKeys_areTrackedAsProvidedOnlyWhenPresent() throws Exception {

        var mapper = new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();

        OpportunityRequest absent = mapper.readValue("{\"title\":\"X\"}", OpportunityRequest.class);
        assertThat(absent.isAmcFromDateProvided()).isFalse();
        assertThat(absent.isAmcToDateProvided()).isFalse();

        OpportunityRequest nulls = mapper.readValue(
                "{\"amcFromDate\":null,\"amcToDate\":\"\"}", OpportunityRequest.class);
        assertThat(nulls.isAmcFromDateProvided()).isTrue();
        assertThat(nulls.isAmcToDateProvided()).isTrue();
        assertThat(nulls.getAmcToDate()).isNull();

        OpportunityRequest set = mapper.readValue("{\"amcFromDate\":\"2026-04-01\"}", OpportunityRequest.class);
        assertThat(set.getAmcFromDate()).isEqualTo(FROM);
        assertThat(set.isAmcToDateProvided()).isFalse();
    }
}
