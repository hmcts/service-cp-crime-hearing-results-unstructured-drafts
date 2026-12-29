package uk.gov.hmcts.cp.unstructureddrafts.services;

import java.util.Optional;
import org.springframework.stereotype.Service;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.RuleError;

/**
 * The reason for use check on save (CRA-500, Story 6, FR-031): placeholder until the reasons
 * requirements are agreed.
 *
 * <p>Only {@code REASON_REQUIRED} is checked: a missing or blank code fails, any other code is
 * accepted. {@code saveDraft} (Story 5A) calls it before anything is written and adds the error to
 * its 422 {@code RULES_FAILED}.</p>
 *
 * <p>TODO CRA-500: deferred until the reference data requirements are final (OQ-003, ADR-003),
 * as sub-reasons may be added: the {@code unstructured-draft-reasons} reference data call as the
 * system user (TC-8), {@code REASON_INVALID}, the exemption for the code already saved on the
 * day's draft, "today" as the London date, and the wording ({@code reason_for_use_text}).</p>
 */
@Service
public class ReasonForUseService {

    private static final RuleError REASON_REQUIRED =
            new RuleError("REASON_REQUIRED", "reasonForUse", "Select a reason for use");

    /**
     * Checks the reason for use.
     *
     * @param reasonForUse the code the user chose, or {@code null}
     * @return the outcome
     */
    public Result check(final String reasonForUse) {
        final Optional<RuleError> error = reasonForUse == null || reasonForUse.isBlank()
                ? Optional.of(REASON_REQUIRED)
                : Optional.empty();
        // No wording until reference data supplies it; the column allows NULL (V1001)
        return new Result(error, null);
    }

    /**
     * The outcome of the check.
     *
     * @param error the rule that failed, or empty when the reason is accepted
     * @param reasonText the wording to store in {@code reason_for_use_text}; {@code null} for now
     */
    public record Result(Optional<RuleError> error, String reasonText) {
    }
}
