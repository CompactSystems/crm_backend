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

/** AMC From / To dates on Leads: persistence, update semantics, range rule, Opportunity link. */
@DataJpaTest
@Import({LeadService.class, OpportunityService.class, FollowUpService.class, CustomerService.class, SalesStageService.class,
        ActivityLogService.class, AccessControlService.class, CurrentUserService.class})
class LeadAmcDatesIntegrationTest {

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

    private LeadRequest withAmc(String company, LocalDate from, LocalDate to) {
        LeadRequest r = request(company, LeadStatus.VALID, admin);
        r.setAmcFromDate(from);
        r.setAmcToDate(to);
        return r;
    }

    @Test
    void createWithBothDates_persistsAndReturnsThem() {

        Lead saved = leadService.createLead(withAmc("AmcCo", FROM, TO));

        Lead reloaded = leadRepository.findById(saved.getId()).orElseThrow();
        assertThat(reloaded.getAmcFromDate()).isEqualTo(FROM);
        assertThat(reloaded.getAmcToDate()).isEqualTo(TO);
        assertThat(saved.getAmcFromDate()).isEqualTo(FROM);
    }

    @Test
    void createWithoutDates_stillWorks_andOneDateAloneIsAllowed() {

        Lead none = leadService.createLead(request("NoAmc", LeadStatus.VALID, admin));
        assertThat(none.getAmcFromDate()).isNull();
        assertThat(none.getAmcToDate()).isNull();

        Lead onlyFrom = leadService.createLead(withAmc("OnlyFrom", FROM, null));
        assertThat(onlyFrom.getAmcFromDate()).isEqualTo(FROM);
        assertThat(onlyFrom.getAmcToDate()).isNull();
    }

    @Test
    void update_savesNewDates() {

        Lead saved = leadService.createLead(withAmc("Upd", FROM, TO));

        LeadRequest edit = withAmc("Upd", FROM.plusYears(1), TO.plusYears(1));
        Lead updated = leadService.updateLead(saved.getId(), edit);

        assertThat(updated.getAmcFromDate()).isEqualTo(FROM.plusYears(1));
        assertThat(updated.getAmcToDate()).isEqualTo(TO.plusYears(1));
    }

    @Test
    void update_withoutTheAmcKeys_keepsStoredDates() {

        Lead saved = leadService.createLead(withAmc("Keep", FROM, TO));

        // an older client: the AMC setters are never called
        LeadRequest edit = request("Keep", LeadStatus.VALID, admin);
        edit.setCity("Nagpur");
        Lead updated = leadService.updateLead(saved.getId(), edit);

        assertThat(updated.getCity()).isEqualTo("Nagpur");
        assertThat(updated.getAmcFromDate()).isEqualTo(FROM);
        assertThat(updated.getAmcToDate()).isEqualTo(TO);
    }

    @Test
    void update_withExplicitNulls_clearsTheDates() {

        Lead saved = leadService.createLead(withAmc("Clear", FROM, TO));

        Lead updated = leadService.updateLead(saved.getId(), withAmc("Clear", null, null));

        assertThat(updated.getAmcFromDate()).isNull();
        assertThat(updated.getAmcToDate()).isNull();
    }

    @Test
    void endBeforeStart_isRejected_onCreateAndUpdate_andNothingIsSaved() {

        assertThatThrownBy(() -> leadService.createLead(withAmc("Bad", TO, FROM)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("AMC To Date cannot be earlier than AMC From Date.");

        Lead saved = leadService.createLead(withAmc("Good", FROM, TO));

        assertThatThrownBy(() -> leadService.updateLead(saved.getId(), withAmc("Good", TO, FROM)))
                .isInstanceOf(IllegalArgumentException.class);

        // only the end date sent: checked against the stored start date
        LeadRequest onlyTo = request("Good", LeadStatus.VALID, admin);
        onlyTo.setAmcToDate(FROM.minusDays(1));
        assertThatThrownBy(() -> leadService.updateLead(saved.getId(), onlyTo))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(leadRepository.findById(saved.getId()).orElseThrow().getAmcToDate()).isEqualTo(TO);
    }

    @Test
    void sameDayPeriod_isAllowed() {
        assertThat(leadService.createLead(withAmc("Same", FROM, FROM)).getAmcToDate()).isEqualTo(FROM);
    }

    @Test
    void existingLeadWithNullDates_loadsAndEdits() {

        Lead old = stored("Legacy Co", LeadStatus.VALID, admin);

        assertThat(leadRepository.findById(old.getId()).orElseThrow().getAmcFromDate()).isNull();
        assertThat(leadService.getLeadById(old.getId()).getAmcToDate()).isNull();
    }

    @Test
    void opportunityReadsTheDatesFromItsOwnLinkedLead_andSurvivesConversion() {

        Lead a = leadService.createLead(withAmc("Alpha", FROM, TO));
        Lead b = leadService.createLead(withAmc("Beta", FROM.plusYears(2), TO.plusYears(2)));

        var oppA = opportunityService.convertLeadToOpportunity(a.getId(), oppRequest());
        var oppB = opportunityService.convertLeadToOpportunity(b.getId(), oppRequest());

        assertThat(oppA.getLead().getAmcFromDate()).isEqualTo(FROM);
        assertThat(oppB.getLead().getAmcToDate()).isEqualTo(TO.plusYears(2));
        // conversion did not duplicate or alter the Lead
        assertThat(leadRepository.findById(a.getId()).orElseThrow().getAmcToDate()).isEqualTo(TO);
        assertThat(leadRepository.count()).isEqualTo(2);
    }

    @Test
    void jsonKeys_areTrackedAsProvidedOnlyWhenPresent() throws Exception {

        var mapper = new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();

        LeadRequest absent = mapper.readValue("{\"companyName\":\"X\"}", LeadRequest.class);
        assertThat(absent.isAmcFromDateProvided()).isFalse();

        LeadRequest nulls = mapper.readValue("{\"amcFromDate\":null,\"amcToDate\":\"\"}", LeadRequest.class);
        assertThat(nulls.isAmcFromDateProvided()).isTrue();
        assertThat(nulls.isAmcToDateProvided()).isTrue();
        assertThat(nulls.getAmcToDate()).isNull();

        LeadRequest set = mapper.readValue("{\"amcFromDate\":\"2026-04-01\"}", LeadRequest.class);
        assertThat(set.getAmcFromDate()).isEqualTo(FROM);
    }
}
