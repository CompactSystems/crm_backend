package com.compact.crm.dto.request;

import com.compact.crm.enums.OutreachChannel;
import com.compact.crm.enums.ProspectActivityType;
import com.compact.crm.enums.ProspectStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

// A note or an outreach attempt (with any response). Not a reminder.
@Getter
@Setter
@NoArgsConstructor
public class ProspectActivityRequest {

    @NotNull(message = "Choose a note or an outreach entry.")
    private ProspectActivityType type;

    private OutreachChannel channel;

    @NotBlank(message = "Please enter the details.")
    @Size(max = 4000, message = "Details can be at most 4000 characters.")
    private String details;

    // outreach only: when it happened (India time); empty = now
    private LocalDateTime occurredAt;

    // optionally change the outreach status with the same entry
    private ProspectStatus outreachStatus;
}
