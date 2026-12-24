package uk.gov.hmcts.cp.unstructureddrafts.controllers.exception;

import java.io.Serial;

/**
 * The draft breaks a structure rule the generated model does not enforce: 400
 * {@code INVALID_REQUEST} (FR-029).
 *
 * <p>The message names the rule for developers only. It must never hold a request value, and the
 * handler neither returns nor logs it.</p>
 */
public class InvalidDraftException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     *
     * @param rule the structure rule broken, without any request value
     */
    public InvalidDraftException(final String rule) {
        super(rule);
    }
}
