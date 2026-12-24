package uk.gov.hmcts.cp.unstructureddrafts.controllers.exception;

import java.io.Serial;
import java.util.List;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.RuleError;

/**
 * The request breaks one or more business rules: 422 {@code RULES_FAILED}, listing every rule that
 * failed in the order given (FR-030 to FR-034).
 */
public class RulesFailedException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    /** The contract's rule errors are not serialisable; this exception is never serialised. */
    private final transient List<RuleError> errors;

    /**
     * Creates the exception.
     *
     * @param errors the rules that failed, in the order to report them; fixed messages only
     */
    public RulesFailedException(final List<RuleError> errors) {
        super("Business rules failed");
        this.errors = List.copyOf(errors);
    }

    /**
     * Returns the rules that failed.
     *
     * @return the rule errors, in order
     */
    public List<RuleError> getErrors() {
        return errors;
    }
}
