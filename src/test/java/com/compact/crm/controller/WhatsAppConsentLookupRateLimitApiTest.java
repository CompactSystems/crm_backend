package com.compact.crm.controller;

import com.compact.crm.entity.Employee;
import com.compact.crm.entity.Permission;
import com.compact.crm.entity.Role;
import com.compact.crm.entity.RolePermission;
import com.compact.crm.enums.Scope;
import com.compact.crm.repository.EmployeeRepository;
import com.compact.crm.repository.PermissionRepository;
import com.compact.crm.repository.RolePermissionRepository;
import com.compact.crm.repository.RoleRepository;
import com.compact.crm.security.JwtService;
import com.compact.crm.security.UserPrincipal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The per-employee limit on the consent lookup, with a budget of five numbers. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(properties = {
        "crm.whatsapp.consent-lookup.rate-limit.max-numbers=5",
        "crm.whatsapp.consent-lookup.rate-limit.window-seconds=600"
})
class WhatsAppConsentLookupRateLimitApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtService jwtService;
    @Autowired private EmployeeRepository employeeRepository;
    @Autowired private RoleRepository roleRepository;
    @Autowired private PermissionRepository permissionRepository;
    @Autowired private RolePermissionRepository rolePermissionRepository;

    @Test
    void limitsTheNumbersEachEmployeeMayCheck(CapturedOutput output) throws Exception {

        Role role = senderRole();
        Employee first = employee("limit-one@test.com", "9333333331", role);
        Employee second = employee("limit-two@test.com", "9333333332", role);

        lookup(first, 3).andExpect(status().isOk());

        // 3 + 3 is over budget: refused, and not counted ...
        lookup(first, 3)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.results").doesNotExist());

        // ... so the 2 that remain can still be used, and then nothing more
        lookup(first, 2).andExpect(status().isOk());
        lookup(first, 1).andExpect(status().isTooManyRequests());

        // one employee's usage does not affect another
        lookup(second, 5).andExpect(status().isOk());

        assertThat(output.getAll()).doesNotContain("9700000");
    }

    private ResultActions lookup(Employee caller, int count) throws Exception {
        String body = IntStream.range(0, count).mapToObj(i -> String.format("\"+9197%08d\"", i))
                .collect(Collectors.joining(",", "{\"phones\":[", "]}"));
        return mockMvc.perform(post("/api/whatsapp-consent/lookup")
                .header("Authorization", "Bearer " + jwtService.generateToken(new UserPrincipal(caller)))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private Role senderRole() {

        Role role = roleRepository.save(Role.builder().name("LOOKUP_LIMITED").rank(10).build());

        Permission send = permissionRepository.findAll().stream()
                .filter(p -> "WHATSAPP_SEND".equals(p.getCode())).findFirst()
                .orElseGet(() -> permissionRepository.save(Permission.builder().code("WHATSAPP_SEND").build()));

        rolePermissionRepository.save(RolePermission.builder().role(role).permission(send).scope(Scope.OWN).build());

        return role;
    }

    private Employee employee(String email, String phone, Role role) {
        return employeeRepository.save(Employee.builder().name("Limit Test").email(email).phone(phone)
                .password("x").role(role).build());
    }
}
