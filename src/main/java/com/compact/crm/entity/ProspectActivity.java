package com.compact.crm.entity;

import com.compact.crm.enums.OutreachChannel;
import com.compact.crm.enums.ProspectActivityType;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.LocalDateTime;

// A prospect's history: notes, outreach, and recorded changes. Append-only.
// Not a task or reminder - nothing here is ever "due".
@Entity
@Table(name = "prospect_activities",
        indexes = @Index(name = "idx_prospect_activity_prospect", columnList = "prospect_id, occurred_at"))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ProspectActivity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "prospect_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Prospect prospect;

    @Enumerated(EnumType.STRING)
    @Column(name = "activity_type", nullable = false, length = 30)
    private ProspectActivityType activityType;

    @Enumerated(EnumType.STRING)
    @Column(length = 30)
    private OutreachChannel channel;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String details;

    @Column(name = "occurred_at", nullable = false)
    private LocalDateTime occurredAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "employee_id")
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private Employee employee;

    // Snapshot, so history stays readable if the employee is deleted.
    @Column(nullable = false)
    private String employeeName;

    @Column(nullable = false)
    private LocalDateTime createdAt;
}
