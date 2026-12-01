package com.compact.crm.security;

import com.compact.crm.entity.Employee;
import com.compact.crm.entity.Role;
import com.compact.crm.repository.EmployeeRepository;
import com.compact.crm.repository.RoleRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * A token issued before an account was deactivated must stop working at once.
 * Only an explicit isActive = false deactivates: a row with no value is active.
 */
@SpringBootTest
@AutoConfigureMockMvc
class DeactivatedAccountTokenTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtService jwtService;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private RoleRepository roleRepository;

    private Employee admin;

    @BeforeEach
    void setUp() {
        Role role = roleRepository.findAll().stream().filter(r -> "ADMIN".equals(r.getName())).findFirst()
                .orElseGet(() -> roleRepository.save(Role.builder().name("ADMIN").rank(100).build()));
        admin = employeeRepository.save(Employee.builder().name("Leaver").email("leaver@test.com")
                .phone("9411111111").password("x").role(role).build());
    }

    @AfterEach
    void cleanUp() {
        employeeRepository.delete(admin);
    }

    private int status(String url, String token) throws Exception {
        return mockMvc.perform(get(url).header("Authorization", "Bearer " + token))
                .andReturn().getResponse().getStatus();
    }

    private void setActive(Boolean active) {
        admin.setIsActive(active);
        admin = employeeRepository.save(admin);
    }

    @Test
    void deactivation_endsAccessForAnAlreadyIssuedToken_onEveryModule() throws Exception {

        String token = jwtService.generateToken(new UserPrincipal(admin));
        assertThat(status("/api/prospects/summary", token)).isEqualTo(200);

        setActive(false);

        for (String url : new String[]{"/api/prospects/summary", "/api/prospects", "/api/leads", "/api/employees"}) {
            assertThat(status(url, token)).as(url).isEqualTo(401);
        }

        setActive(true);
        assertThat(status("/api/prospects/summary", token)).isEqualTo(200);
    }

    @Test
    void anAccountWithNoActiveValue_isStillActive() throws Exception {

        String token = jwtService.generateToken(new UserPrincipal(admin));
        setActive(null);

        // the stored value really is empty, not defaulted again on save
        assertThat(employeeRepository.findById(admin.getId()).orElseThrow().getIsActive()).isNull();
        assertThat(status("/api/prospects/summary", token)).isEqualTo(200);
    }
}
