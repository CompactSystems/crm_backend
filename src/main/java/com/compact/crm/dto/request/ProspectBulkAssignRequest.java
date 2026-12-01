package com.compact.crm.dto.request;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
@NoArgsConstructor
public class ProspectBulkAssignRequest {

    @NotEmpty(message = "At least one id is required")
    @Size(max = 1000, message = "Assign at most 1000 prospects at a time.")
    private List<Long> ids;

    @NotNull(message = "Please select an Assigned Employee.")
    private Long assignedEmployeeId;
}
