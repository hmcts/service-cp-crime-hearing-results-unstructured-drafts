package uk.gov.hmcts.cp.unstructureddrafts.domain;

/**
 * The priority the user gave the results. Maps the Postgres enum {@code submission_priority_enum} ({@code V1001}).
 */
public enum SubmissionPriority {
    /** Urgent. */
    URGENT,
    /** Not urgent. */
    NON_URGENT
}
