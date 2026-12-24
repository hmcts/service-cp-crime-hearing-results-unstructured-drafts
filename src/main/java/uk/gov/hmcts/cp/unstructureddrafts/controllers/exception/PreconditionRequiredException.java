package uk.gov.hmcts.cp.unstructureddrafts.controllers.exception;

import java.io.Serial;

/**
 * A save came with a blank {@code If-Match}: 428 {@code PRECONDITION_REQUIRED}, as a missing one
 * does (FR-011, ADR-008).
 */
public class PreconditionRequiredException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     */
    public PreconditionRequiredException() {
        super("If-Match is blank");
    }
}
