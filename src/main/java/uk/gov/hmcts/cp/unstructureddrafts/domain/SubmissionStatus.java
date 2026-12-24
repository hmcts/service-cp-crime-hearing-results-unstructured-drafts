package uk.gov.hmcts.cp.unstructureddrafts.domain;

/**
 * Whether a {@code submission} row is the day's working draft or a submitted version. Maps the Postgres enum {@code submission_status_enum} ({@code V1001}).
 */
public enum SubmissionStatus {
    /** The working draft; at most one per hearing day. */
    DRAFT,
    /** A submitted version; never changed again. */
    SUBMITTED
}
