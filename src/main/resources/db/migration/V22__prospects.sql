-- Prospects / Enrichment (ADMIN only, see controller.ProspectController):
-- enriched contacts that are not yet Leads. Purely additive: four new tables,
-- nothing existing is changed. Prospects deliberately have no relationship to
-- follow-ups.
--
--  * prospects: one enriched person. There is deliberately NO unique rule on
--    e-mail or LinkedIn URL - shared addresses and reviewed "possible matches"
--    are legitimate; duplicates are decided by service.prospect.ProspectMatcher.
--    A prospect is converted when converted_at is set. converted_lead_id is
--    unique (one Lead belongs to at most one prospect); it becomes NULL if that
--    Lead is later deleted, and the prospect stays converted.
--  * prospect_activities: notes, outreach, status / assignment / conversion history.
--  * prospect_import_batches: one confirmed import and its row report (the
--    uploaded file itself is not stored).
--  * prospect_identity_locks: fixed lock rows. An import locks only the rows its
--    contact identifiers hash to, so two imports cannot both insert the same
--    person, while unrelated rows do not wait for each other.
--
-- Every reference to a lead or an employee is ON DELETE SET NULL so that
-- deleting a lead or an employee keeps working exactly as before.

CREATE TABLE IF NOT EXISTS prospect_import_batches (
    id                    BIGSERIAL    PRIMARY KEY,
    file_name             VARCHAR(255) NOT NULL,
    file_sha256           VARCHAR(64)  NOT NULL,
    submission_id         VARCHAR(64)  NOT NULL,
    provider              VARCHAR(100) NOT NULL,
    sheet_name            VARCHAR(255) NULL,
    status                VARCHAR(30)  NOT NULL,
    imported_by_employee_id BIGINT     NULL REFERENCES employees (id) ON DELETE SET NULL,
    imported_by_name      VARCHAR(255) NOT NULL,
    rows_read             INTEGER      NOT NULL DEFAULT 0,
    created_count         INTEGER      NOT NULL DEFAULT 0,
    duplicate_count       INTEGER      NOT NULL DEFAULT 0,
    review_skipped_count  INTEGER      NOT NULL DEFAULT 0,
    invalid_count         INTEGER      NOT NULL DEFAULT 0,
    failed_count          INTEGER      NOT NULL DEFAULT 0,
    row_report            TEXT         NULL,
    created_at            TIMESTAMP    NOT NULL,
    completed_at          TIMESTAMP    NULL,
    CONSTRAINT uq_prospect_batch_submission UNIQUE (submission_id)
);

CREATE INDEX IF NOT EXISTS idx_prospect_batch_sha ON prospect_import_batches (file_sha256);
CREATE INDEX IF NOT EXISTS idx_prospect_batch_created ON prospect_import_batches (created_at);

CREATE TABLE IF NOT EXISTS prospects (
    id                        BIGSERIAL    PRIMARY KEY,
    version                   BIGINT       NOT NULL DEFAULT 0,

    first_name                VARCHAR(255) NULL,
    last_name                 VARCHAR(255) NULL,
    full_name                 VARCHAR(255) NOT NULL,
    job_title                 VARCHAR(255) NULL,
    seniority                 VARCHAR(255) NULL,
    department                VARCHAR(500) NULL,

    email                     VARCHAR(255) NULL,
    secondary_email           VARCHAR(255) NULL,
    email_status              VARCHAR(100) NULL,
    work_phone                VARCHAR(100) NULL,
    mobile_phone              VARCHAR(100) NULL,
    linkedin_url              VARCHAR(500) NULL,
    city                      VARCHAR(255) NULL,
    state                     VARCHAR(255) NULL,
    country                   VARCHAR(255) NULL,
    postal_code               VARCHAR(50)  NULL,

    company_name              VARCHAR(255) NULL,
    company_website           VARCHAR(500) NULL,
    company_linkedin_url      VARCHAR(500) NULL,
    company_phone             VARCHAR(100) NULL,
    company_address           VARCHAR(500) NULL,
    company_city              VARCHAR(255) NULL,
    company_state             VARCHAR(255) NULL,
    company_country           VARCHAR(255) NULL,
    industry                  VARCHAR(255) NULL,
    company_description       TEXT         NULL,
    fit_notes                 TEXT         NULL,
    target_titles             TEXT         NULL,

    -- comparison keys, maintained by the application
    email_key                 VARCHAR(255) NULL,
    secondary_email_key       VARCHAR(255) NULL,
    linkedin_key              VARCHAR(500) NULL,
    work_phone_key            VARCHAR(20)  NULL,
    mobile_phone_key          VARCHAR(20)  NULL,
    name_key                  VARCHAR(255) NULL,
    company_key               VARCHAR(255) NULL,

    outreach_status           VARCHAR(30)  NOT NULL,
    next_action               VARCHAR(500) NULL,
    last_contacted_at         TIMESTAMP    NULL,
    assigned_employee_id      BIGINT       NULL REFERENCES employees (id) ON DELETE SET NULL,

    provider                  VARCHAR(100) NULL,
    source_owner              VARCHAR(255) NULL,
    source_data               TEXT         NULL,
    import_batch_id           BIGINT       NULL REFERENCES prospect_import_batches (id),

    converted_at              TIMESTAMP    NULL,
    converted_lead_id         BIGINT       NULL REFERENCES leads (id) ON DELETE SET NULL,
    converted_by_employee_id  BIGINT       NULL REFERENCES employees (id) ON DELETE SET NULL,

    created_at                TIMESTAMP    NOT NULL,
    updated_at                TIMESTAMP    NOT NULL,

    CONSTRAINT uq_prospect_converted_lead UNIQUE (converted_lead_id),
    CONSTRAINT chk_prospect_outreach_status CHECK (outreach_status IN
        ('UNCONTACTED', 'CONTACTED', 'INTERESTED', 'NOT_INTERESTED', 'UNRESPONSIVE'))
);

CREATE INDEX IF NOT EXISTS idx_prospect_email_key ON prospects (email_key);
CREATE INDEX IF NOT EXISTS idx_prospect_secondary_email_key ON prospects (secondary_email_key);
CREATE INDEX IF NOT EXISTS idx_prospect_linkedin_key ON prospects (linkedin_key);
CREATE INDEX IF NOT EXISTS idx_prospect_work_phone_key ON prospects (work_phone_key);
CREATE INDEX IF NOT EXISTS idx_prospect_mobile_phone_key ON prospects (mobile_phone_key);
CREATE INDEX IF NOT EXISTS idx_prospect_company_name_key ON prospects (company_key, name_key);
CREATE INDEX IF NOT EXISTS idx_prospect_status ON prospects (outreach_status);
CREATE INDEX IF NOT EXISTS idx_prospect_assignee ON prospects (assigned_employee_id);
CREATE INDEX IF NOT EXISTS idx_prospect_batch ON prospects (import_batch_id);
CREATE INDEX IF NOT EXISTS idx_prospect_created ON prospects (created_at);

CREATE TABLE IF NOT EXISTS prospect_activities (
    id            BIGSERIAL    PRIMARY KEY,
    prospect_id   BIGINT       NOT NULL REFERENCES prospects (id) ON DELETE CASCADE,
    activity_type VARCHAR(30)  NOT NULL,
    channel       VARCHAR(30)  NULL,
    details       TEXT         NOT NULL,
    occurred_at   TIMESTAMP    NOT NULL,
    employee_id   BIGINT       NULL REFERENCES employees (id) ON DELETE SET NULL,
    employee_name VARCHAR(255) NOT NULL,
    created_at    TIMESTAMP    NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_prospect_activity_prospect ON prospect_activities (prospect_id, occurred_at);

CREATE TABLE IF NOT EXISTS prospect_identity_locks (
    id INTEGER PRIMARY KEY
);

INSERT INTO prospect_identity_locks (id)
SELECT g FROM generate_series(0, 255) AS g
WHERE NOT EXISTS (SELECT 1 FROM prospect_identity_locks l WHERE l.id = g);
