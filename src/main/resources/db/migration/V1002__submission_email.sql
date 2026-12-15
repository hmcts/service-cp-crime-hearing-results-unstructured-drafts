-- ============================================================================
-- Submission Email - Initial Schema (PostgreSQL 17+)
-- ============================================================================

-- ----------------------------------------------------------------------------
-- Enumerations (align with OpenAPI)
-- ----------------------------------------------------------------------------
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_type WHERE typname = 'submission_email_status_enum') THEN
        CREATE TYPE submission_email_status_enum AS ENUM ('SENDING', 'SENT', 'FAILED_TO_SEND', 'NOT_EMAILED_NO_INBOX');
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_type WHERE typname = 'submission_email_route_enum') THEN
        CREATE TYPE submission_email_route_enum AS ENUM ('GATEWAY', 'LEGACY');
    END IF;
END $$;

-- ----------------------------------------------------------------------------
-- Submission Email DDL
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

-- ----------------------------------------------------------------------------
-- Define indices
-- ----------------------------------------------------------------------------
CREATE UNIQUE INDEX IF NOT EXISTS ux_se_notification_id
    ON submission_email (notification_id);
COMMENT ON INDEX ux_se_notification_id IS
'Serves as the reply listener; one version per gateway notification.';
