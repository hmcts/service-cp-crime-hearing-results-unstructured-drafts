-- ============================================================================
-- Submission - Initial Schema (PostgreSQL 17+)
-- ============================================================================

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
END $$;

-- ----------------------------------------------------------------------------
-- Submission table DDL
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS submission (
    id                  UUID        NOT NULL,
    submission_id       UUID        NOT NULL,
    hearing_id          UUID        NOT NULL,
    hearing_day         DATE        NOT NULL,
    submission_version  INTEGER,
    status              submission_status_enum NOT NULL DEFAULT 'DRAFT',
    based_on_id         UUID,
    row_version         INTEGER     NOT NULL DEFAULT 0,
    priority            submission_priority_enum,
    announced_time      TIME,
    content             JSONB       NOT NULL,
    hearing_ids         UUID[]      NOT NULL,
    court_centre_id     UUID        NOT NULL,
    court_room_id       UUID        NOT NULL,
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_by          UUID        NOT NULL,
    submitted_at        TIMESTAMPTZ,
    submitted_by        UUID,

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
COMMENT ON TABLE submission IS 'Submission per hearing_id and hearing_day.';

-- ----------------------------------------------------------------------------
-- Define indices
-- ----------------------------------------------------------------------------
CREATE UNIQUE INDEX IF NOT EXISTS ux_sub_one_draft_per_submission
    ON submission (submission_id)
    WHERE status = 'DRAFT';
COMMENT ON INDEX ux_sub_one_draft_per_submission IS
'Only one DRAFT row per submission_id (hearing sitting day).';

CREATE UNIQUE INDEX ux_sub_one_draft_per_hearing_day
    ON submission (hearing_id, hearing_day)
    WHERE status = 'DRAFT';
COMMENT ON INDEX ux_sub_one_draft_per_hearing_day IS
'Only one DRAFT row per hearing_id and hearing_day (hearing sitting day).';

CREATE INDEX IF NOT EXISTS idx_sub_submission_id
    ON submission (submission_id);
COMMENT ON INDEX idx_sub_submission_id IS
'Fetch submission_id (hearing sitting day).';

CREATE INDEX IF NOT EXISTS idx_sub_hearing_id_hearing_day_submission_id
    ON submission (hearing_id, hearing_day, submission_id);
COMMENT ON INDEX idx_sub_hearing_id_hearing_day_submission_id IS
'Fetch submission_ids for hearing id and day (hearing sitting day).';

CREATE INDEX IF NOT EXISTS idx_sub_hearing_ids
    ON submission USING GIN (hearing_ids);
COMMENT ON INDEX idx_sub_hearing_ids IS
'Serves the hearing send status; only used by queries written with the @> operator.';
