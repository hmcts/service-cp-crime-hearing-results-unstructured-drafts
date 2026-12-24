package uk.gov.hmcts.cp.unstructureddrafts.domain;

/**
 * The route a version's email took. Maps the Postgres enum {@code submission_email_route_enum} ({@code V1001}).
 */
public enum EmailRoute {
    /** Through the notification gateway. */
    GATEWAY,
    /** Through the legacy route. */
    LEGACY
}
