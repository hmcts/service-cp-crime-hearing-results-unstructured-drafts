package uk.gov.hmcts.cp.unstructureddrafts.controllers.exception;

/**
 * A service this one calls while handling a request; it decides which code a dependency failure
 * carries (design 12).
 */
public enum Dependency {
    /** {@code hearing.get.hearing}, called as the user. */
    HEARING,
    /** The reasons for use, called as the system user. */
    REFERENCE_DATA
}
