-- ============================================================================
-- Unstructured drafts: data model (PostgreSQL 17+), LLD section 2
-- ============================================================================
--   submission        one row per draft or submitted version of a hearing sitting day
--   submission_email  one row per submitted version: the email and its outcome
--
-- A SUBMITTED row is never updated. The service enforces that, not the database: every update
-- is conditional on status = 'DRAFT' and the expected row_version (409 DRAFT_CHANGED otherwise).

-- ----------------------------------------------------------------------------
-- Enumerations (align with OpenAPI)
-- ----------------------------------------------------------------------------
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_type WHERE typname = 'submission_status_enum') THEN
        CREATE TYPE submission_status_enum AS ENUM ('DRAFT', 'SUBMITTED');
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_type WHERE typname = 'submission_priority_enum') THEN
        CREATE TYPE submission_priority_enum AS ENUM ('URGENT', 'NON_URGENT');
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_type WHERE typname = 'submission_email_status_enum') THEN
        CREATE TYPE submission_email_status_enum AS ENUM ('SENDING', 'SENT', 'FAILED_TO_SEND', 'NOT_EMAILED_NO_INBOX');
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_type WHERE typname = 'submission_email_route_enum') THEN
        CREATE TYPE submission_email_route_enum AS ENUM ('GATEWAY', 'LEGACY');
    END IF;
END $$;

-- ----------------------------------------------------------------------------
-- submission
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS submission (
    id                   UUID         NOT NULL,
    submission_id        UUID         NOT NULL,
    hearing_id           UUID         NOT NULL,
    hearing_day          DATE         NOT NULL,
    submission_version   INTEGER,
    status               submission_status_enum NOT NULL DEFAULT 'DRAFT',
    based_on_id          UUID,
    row_version          INTEGER      NOT NULL DEFAULT 0,
    priority             submission_priority_enum,
    -- HH:mm as entered: a save keeps whatever was typed and submit checks it (422), so this is text
    announced_time       VARCHAR(5),
    -- Code from the reference data reasons for use (contract ReasonForUse, maxLength 50)
    reason_for_use       VARCHAR(50),
    -- Its wording, set by the service from reference data and frozen on submit (maxLength 200)
    reason_for_use_text  VARCHAR(200),
    content              JSONB        NOT NULL,
    court_centre_id      UUID         NOT NULL,
    court_room_id        UUID         NOT NULL,
    updated_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_by           UUID         NOT NULL,
    submitted_at         TIMESTAMPTZ,
    submitted_by         UUID,

    CONSTRAINT pk_submission PRIMARY KEY (id),
    CONSTRAINT uq_sub_submission_id_version UNIQUE (submission_id, submission_version),
    CONSTRAINT uq_sub_hearing_day_version UNIQUE (hearing_id, hearing_day, submission_version),
    CONSTRAINT fk_sub_based_on FOREIGN KEY (based_on_id) REFERENCES submission (id),

    CONSTRAINT chk_sub_status_version CHECK (
        (status = 'DRAFT'     AND submission_version IS NULL) OR
        (status = 'SUBMITTED' AND submission_version IS NOT NULL)
    ),
    CONSTRAINT chk_sub_submission_version_positive CHECK (submission_version IS NULL OR submission_version >= 1),
    CONSTRAINT chk_sub_row_version_non_negative CHECK (row_version >= 0)
);
COMMENT ON TABLE submission IS
'One row per draft or submitted version of one hearing sitting day (hearing_id, hearing_day).';
COMMENT ON CONSTRAINT uq_sub_hearing_day_version ON submission IS
'One submission ID per hearing day; also serves the hearing send status.';

-- At most one draft per hearing day. On the hearing and day, not submission_id: two users making
-- the day's first save together would each get a new submission ID. A table constraint cannot
-- take a WHERE, so this is a unique index.
CREATE UNIQUE INDEX IF NOT EXISTS ux_sub_one_draft_per_hearing_day
    ON submission (hearing_id, hearing_day)
    WHERE status = 'DRAFT';
COMMENT ON INDEX ux_sub_one_draft_per_hearing_day IS
'Only one DRAFT row per hearing_id and hearing_day (hearing sitting day).';

-- ----------------------------------------------------------------------------
-- submission_email
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS submission_email (
    submission_id       UUID         NOT NULL,
    submission_version  INTEGER      NOT NULL,
    notification_id     UUID,
    email_status        submission_email_status_enum  NOT NULL DEFAULT 'SENDING',
    email_route         submission_email_route_enum,
    sent_to_inbox       VARCHAR(320),
    sent_at             TIMESTAMPTZ,
    failed_at           TIMESTAMPTZ,
    error_code          VARCHAR(64),
    late_result         submission_email_status_enum,
    late_result_at      TIMESTAMPTZ,

    CONSTRAINT pk_submission_email PRIMARY KEY (submission_id, submission_version),
    CONSTRAINT fk_se_submission_version FOREIGN KEY (submission_id, submission_version)
        REFERENCES submission (submission_id, submission_version),
    CONSTRAINT chk_se_submission_version_positive CHECK (submission_version >= 1)
);
COMMENT ON TABLE submission_email IS
'The email of one submitted version and its outcome; one row per SUBMITTED submission row.';

CREATE UNIQUE INDEX IF NOT EXISTS ux_se_notification_id
    ON submission_email (notification_id);
COMMENT ON INDEX ux_se_notification_id IS
'Serves the reply listener; one version per gateway notification.';
