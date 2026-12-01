package com.compact.crm.entity;

import com.compact.crm.enums.ProspectStatus;
import com.compact.crm.service.prospect.ProspectNormalizer;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.LocalDateTime;

// An enriched contact that is not (yet) a Lead - migration V22. Never returned
// to the API directly (see dto.response.ProspectViews).
//
// There is deliberately no unique rule on e-mail or LinkedIn: duplicates are
// decided by service.prospect.ProspectMatcher. The *Key columns are comparison
// keys derived from the display values on every save; the display values are
// stored as given.
@Entity
@Table(name = "prospects",
        indexes = {
                @Index(name = "idx_prospect_email_key", columnList = "email_key"),
                @Index(name = "idx_prospect_secondary_email_key", columnList = "secondary_email_key"),
                @Index(name = "idx_prospect_linkedin_key", columnList = "linkedin_key"),
                @Index(name = "idx_prospect_work_phone_key", columnList = "work_phone_key"),
                @Index(name = "idx_prospect_mobile_phone_key", columnList = "mobile_phone_key"),
                @Index(name = "idx_prospect_company_name_key", columnList = "company_key, name_key"),
                @Index(name = "idx_prospect_status", columnList = "outreach_status"),
                @Index(name = "idx_prospect_assignee", columnList = "assigned_employee_id"),
                @Index(name = "idx_prospect_batch", columnList = "import_batch_id"),
                @Index(name = "idx_prospect_created", columnList = "created_at")
        },
        uniqueConstraints = @UniqueConstraint(name = "uq_prospect_converted_lead", columnNames = "converted_lead_id"))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Prospect {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Optimistic lock: a stale edit form is rejected instead of overwriting.
    @Version
    @Column(nullable = false)
    private long version;

    private String firstName;
    private String lastName;
    @Column(nullable = false)
    private String fullName;
    private String jobTitle;
    private String seniority;
    @Column(length = 500)
    private String department;

    private String email;
    private String secondaryEmail;
    @Column(length = 100)
    private String emailStatus;
    @Column(length = 100)
    private String workPhone;
    @Column(length = 100)
    private String mobilePhone;
    @Column(length = 500)
    private String linkedinUrl;
    private String city;
    private String state;
    private String country;
    @Column(length = 50)
    private String postalCode;

    private String companyName;
    @Column(length = 500)
    private String companyWebsite;
    @Column(length = 500)
    private String companyLinkedinUrl;
    @Column(length = 100)
    private String companyPhone;
    @Column(length = 500)
    private String companyAddress;
    private String companyCity;
    private String companyState;
    private String companyCountry;
    private String industry;
    @Column(columnDefinition = "TEXT")
    private String companyDescription;
    // Enrichment notes, e.g. why the company may be a fit for UPS products.
    @Column(columnDefinition = "TEXT")
    private String fitNotes;
    @Column(columnDefinition = "TEXT")
    private String targetTitles;

    @Column(name = "email_key")
    private String emailKey;
    @Column(name = "secondary_email_key")
    private String secondaryEmailKey;
    @Column(name = "linkedin_key", length = 500)
    private String linkedinKey;
    @Column(name = "work_phone_key", length = 20)
    private String workPhoneKey;
    @Column(name = "mobile_phone_key", length = 20)
    private String mobilePhoneKey;
    @Column(name = "name_key")
    private String nameKey;
    @Column(name = "company_key")
    private String companyKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "outreach_status", nullable = false, length = 30)
    private ProspectStatus outreachStatus;

    // Free descriptive text only; never scheduled or counted as due.
    @Column(length = 500)
    private String nextAction;

    private LocalDateTime lastContactedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assigned_employee_id")
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private Employee assignedEmployee;

    @Column(length = 100)
    private String provider;
    private String sourceOwner;
    // JSON of the source columns that were not mapped to a field above.
    @Column(columnDefinition = "TEXT")
    private String sourceData;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "import_batch_id")
    private ProspectImportBatch importBatch;

    private LocalDateTime convertedAt;

    // Null while unconverted, and also if the resulting Lead was later deleted;
    // convertedAt is what says the prospect was converted.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "converted_lead_id")
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private Lead convertedLead;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "converted_by_employee_id")
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private Employee convertedBy;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(nullable = false)
    private LocalDateTime updatedAt;

    public boolean isConverted() {
        return convertedAt != null;
    }

    public void refreshKeys() {
        emailKey = ProspectNormalizer.email(email);
        secondaryEmailKey = ProspectNormalizer.email(secondaryEmail);
        linkedinKey = ProspectNormalizer.linkedin(linkedinUrl);
        // A number equal to the company phone identifies the company, not the person.
        workPhoneKey = ProspectNormalizer.personalPhone(workPhone, companyPhone);
        mobilePhoneKey = ProspectNormalizer.personalPhone(mobilePhone, companyPhone);
        nameKey = ProspectNormalizer.name(fullName);
        companyKey = ProspectNormalizer.company(companyName);
    }

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
        updatedAt = LocalDateTime.now();
        refreshKeys();
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
        refreshKeys();
    }
}
