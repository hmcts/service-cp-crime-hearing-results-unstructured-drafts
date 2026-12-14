-- ============================================================================
-- Unstructured drafts: schema foundation (PostgreSQL 17)
-- ============================================================================
-- Flyway creates the service's schema, unstructured_drafts (spring.flyway.schemas), before this
-- migration runs, and keeps its history table there. The schema has the database user's name, so
-- Postgres's default search_path ("$user", public) puts every connection in it.
--
-- The tables come in later migrations, as the LLD (section 2, data model) sets out:
--   submission        one row per draft or submitted version of a hearing sitting day
--   submission_email  one row per submitted version: the email and its outcome
-- with the partial unique index (one DRAFT per submission_id), unique (submission_id, number),
-- unique (hearing_id, hearing_day, number), the DRAFT/SUBMITTED number check, the trigger refusing
-- updates to SUBMITTED rows, and the GIN index on hearing_ids. The outbox and task tables belong to
-- cp-task-manager.

COMMENT ON SCHEMA unstructured_drafts IS
    'Owned by service-cp-crime-hearing-results-unstructured-drafts; managed by Flyway';
