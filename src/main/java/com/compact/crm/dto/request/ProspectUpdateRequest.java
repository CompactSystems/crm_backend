package com.compact.crm.dto.request;

import com.compact.crm.enums.ProspectStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.Map;

// A partial edit: anything omitted (or null) stays as it is; an empty string
// clears that value. `version` is the one the edit form was loaded with.
@Getter
@Setter
@NoArgsConstructor
public class ProspectUpdateRequest {

    @NotNull(message = "Reload the prospect and try again.")
    private Long version;

    // field key -> new value; keys as in service.prospect.ProspectField
    private Map<String, String> fields;

    private ProspectStatus outreachStatus;

    @Size(max = 500, message = "Next action can be at most 500 characters.")
    private String nextAction;

    private Long assignedEmployeeId;

    // true removes the assignee (an omitted assignedEmployeeId means "no change")
    private boolean unassign;
}
