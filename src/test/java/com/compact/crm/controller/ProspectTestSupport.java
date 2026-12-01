package com.compact.crm.controller;

import com.compact.crm.entity.*;
import com.compact.crm.enums.LeadStatus;
import com.compact.crm.enums.LeadValidity;
import com.compact.crm.repository.*;
import com.compact.crm.security.JwtService;
import com.compact.crm.security.UserPrincipal;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

// Shared fixtures for the prospect API tests: real security chain, controllers
// and H2. NOT @Transactional - the import commits row by row and the
// concurrency tests need committed data - so everything is deleted afterwards.
@SpringBootTest
@AutoConfigureMockMvc
abstract class ProspectTestSupport {

    @Autowired protected MockMvc mockMvc;
    @Autowired protected JwtService jwtService;
    @Autowired protected EmployeeRepository employeeRepository;
    @Autowired protected RoleRepository roleRepository;
    @Autowired protected IndustryRepository industryRepository;
    @Autowired protected LeadSourceMasterRepository leadSourceMasterRepository;
    @Autowired protected ProductRepository productRepository;
    @Autowired protected LeadRepository leadRepository;
    @Autowired protected CustomerRepository customerRepository;
    @Autowired protected ProspectRepository prospectRepository;
    @Autowired protected ProspectActivityRepository activityRepository;
    @Autowired protected ProspectImportBatchRepository batchRepository;
    @Autowired protected ActivityLogRepository activityLogRepository;
    @Autowired protected FollowUpRepository followUpRepository;

    protected final ObjectMapper json = new ObjectMapper();

    protected Employee admin;
    protected Employee manager;
    protected Employee staff;
    protected Industry industry;
    protected LeadSourceMaster source;
    protected Product product;

    private final List<Employee> employees = new ArrayList<>();

    @BeforeEach
    void baseSetUp() {
        admin = employee("Prospect Admin", "pr-admin@test.com", "9400000001", role("ADMIN", 100));
        manager = employee("Prospect Manager", "pr-mgr@test.com", "9400000002", role("MANAGER", 50));
        staff = employee("Prospect Staff", "pr-staff@test.com", "9400000003", role("EMPLOYEE", 10));
        industry = industryRepository.save(Industry.builder().name("Prospect Test Industry").build());
        source = leadSourceMasterRepository.save(LeadSourceMaster.builder().name("Prospect Test Source").build());
        product = productRepository.save(Product.builder().name("Prospect Test UPS").build());
    }

    @AfterEach
    void baseCleanUp() {
        activityRepository.deleteAll();
        prospectRepository.deleteAll();
        batchRepository.deleteAll();
        customerRepository.deleteAll();
        leadRepository.deleteAll();
        activityLogRepository.deleteAll();
        employeeRepository.deleteAll(employees);
        employees.clear();
        productRepository.delete(product);
        industryRepository.delete(industry);
        leadSourceMasterRepository.delete(source);
    }

    private Role role(String name, int rank) {
        return roleRepository.findAll().stream().filter(r -> name.equals(r.getName())).findFirst()
                .orElseGet(() -> roleRepository.save(Role.builder().name(name).rank(rank).build()));
    }

    protected Employee employee(String name, String email, String phone, Role role) {
        Employee e = employeeRepository.save(Employee.builder()
                .name(name).email(email).phone(phone).password("x").role(role).build());
        employees.add(e);
        return e;
    }

    protected String bearer(Employee e) {
        return "Bearer " + jwtService.generateToken(new UserPrincipal(e));
    }

    protected Lead existingLead(String company, String contact, String email, String phone) {
        return leadRepository.save(Lead.builder()
                .companyName(company).contactPerson(contact).email(email).phone(phone)
                .leadStatus(LeadStatus.NEW).leadValidity(LeadValidity.VALID)
                .industry(industry).leadSource(source).assignedEmployee(admin).build());
    }

    // ---- HTTP -----------------------------------------------------------------

    protected record Reply(int status, JsonNode body, MvcResult result) {
    }

    protected Reply call(MockHttpServletRequestBuilder request, Employee as, Object body) {
        try {
            if (as != null) {
                request.header("Authorization", bearer(as));
            }
            if (body != null) {
                request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
            }
            MvcResult result = mockMvc.perform(request).andReturn();
            String text = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
            JsonNode node = text.startsWith("{") || text.startsWith("[") ? json.readTree(text) : null;
            return new Reply(result.getResponse().getStatus(), node, result);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    protected JsonNode ok(Reply reply) {
        assertThat(reply.status()).as("body: %s", reply.body()).isEqualTo(200);
        return reply.body();
    }

    protected JsonNode adminGet(String url) {
        return ok(call(get(url), admin, null));
    }

    protected Reply adminPost(String url, Object body) {
        return call(post(url), admin, body);
    }

    protected Reply adminPut(String url, Object body) {
        return call(put(url), admin, body);
    }

    // ---- import helpers -------------------------------------------------------

    protected static final String HEADER =
            "First Name,Last Name,Title,Company Name,Email,Work Direct Phone,Person Linkedin Url,Corporate Phone,City,State\n";

    protected static Map<String, Object> fileRequest(String csv) {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("fileName", "prospects.csv");
        request.put("content", csv.getBytes(StandardCharsets.UTF_8));
        return request;
    }

    // analyze + preview with the suggested mapping; returns the confirm request
    protected Map<String, Object> previewed(String csv, JsonNode[] previewOut) {

        Map<String, Object> request = fileRequest(csv);
        JsonNode analysis = ok(adminPost("/api/prospects/import/analyze", request));
        JsonNode sheet = analysis.get("sheets").get(0);

        request.put("sheetName", sheet.get("name").asText());
        request.put("mapping", json.convertValue(sheet.get("suggestedMapping"), Map.class));
        request.put("provider", "Apollo");

        JsonNode preview = ok(adminPost("/api/prospects/import/preview", request));
        if (previewOut != null) {
            previewOut[0] = preview;
        }

        request.put("fileSha256", preview.get("fileSha256").asText());
        request.put("reviewToken", preview.get("reviewToken").asText());
        request.put("submissionId", preview.get("submissionId").asText());

        return request;
    }

    protected JsonNode importCsv(String csv) {
        return ok(adminPost("/api/prospects/import/confirm", previewed(csv, null)));
    }

    protected Prospect prospectNamed(String fullName) {
        return prospectRepository.findAll().stream()
                .filter(p -> p.getFullName().equals(fullName)).findFirst().orElseThrow();
    }
}
