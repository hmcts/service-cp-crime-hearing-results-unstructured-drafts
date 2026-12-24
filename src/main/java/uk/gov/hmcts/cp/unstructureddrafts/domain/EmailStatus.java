package uk.gov.hmcts.cp.unstructureddrafts.domain;

/**
 * The outcome of a version's email to the courthouse admin inbox. Maps the Postgres enum {@code submission_email_status_enum} ({@code V1001}).
 */
public enum EmailStatus {
    /** Being sent. */
    SENDING,
    /** Sent. */
    SENT,
    /** Could not be sent. */
    FAILED_TO_SEND,
    /** Not sent: the court has no inbox. */
    NOT_EMAILED_NO_INBOX
}
