-- ============================================================================
-- Unstructured drafts: schema foundation (PostgreSQL 17+)
-- ============================================================================
-- The tables come in later migrations, as the LLD (section 2, data model) sets out:
--   submission        one row per draft or submitted version of a hearing sitting day
--   submission_email  one row per submitted version: the email and its outcome

COMMENT ON SCHEMA public IS
    'Owned by service-cp-crime-hearing-results-unstructured-drafts; managed by Flyway';
