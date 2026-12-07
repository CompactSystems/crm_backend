package com.compact.crm.dto.request;

import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class AssignEmployeeRequest {

    @NotNull(message = "Employee is required")
    private Long employeeId;
}
