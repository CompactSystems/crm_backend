package com.compact.crm.entity;

import com.compact.crm.enums.ProspectImportStatus;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.LocalDateTime;

// One confirmed prospect import and its outcome (migration V22). The uploaded
// file is not stored. rowReport is JSON: the rows that were NOT created, with
// their row numbers and reasons.
@Entity
@Table(name = "prospect_import_batches",
        indexes = {
                @Index(name = "idx_prospect_batch_sha", columnList = "file_sha256"),
                @Index(name = "idx_prospect_batch_created", columnList = "created_at")
        },
        uniqueConstraints = @UniqueConstraint(name = "uq_prospect_batch_submission", columnNames = "submission_id"))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ProspectImportBatch {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "file_name", nullable = false)
    private String fileName;

    @Column(name = "file_sha256", nullable = false, length = 64)
    private String fileSha256;

    @Column(name = "submission_id", nullable = false, length = 64)
    private String submissionId;

    @Column(nullable = false, length = 100)
    private String provider;

    private String sheetName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private ProspectImportStatus status;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "imported_by_employee_id")
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private Employee importedBy;

    @Column(nullable = false)
    private String importedByName;

    private int rowsRead;
    private int createdCount;
    private int duplicateCount;
    private int reviewSkippedCount;
    private int invalidCount;
    private int failedCount;

    @Column(columnDefinition = "TEXT")
    private String rowReport;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    private LocalDateTime completedAt;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
    }
}
