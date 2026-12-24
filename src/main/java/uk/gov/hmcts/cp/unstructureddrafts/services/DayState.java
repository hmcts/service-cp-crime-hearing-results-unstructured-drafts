package uk.gov.hmcts.cp.unstructureddrafts.services;

import java.util.Objects;
import java.util.Optional;
import uk.gov.hmcts.cp.unstructureddrafts.domain.Submission;
import uk.gov.hmcts.cp.unstructureddrafts.domain.SubmissionEmail;

/**
 * What is stored for one hearing sitting day, read in one transaction (design 4, 8.1).
 *
 * @param draft the day's DRAFT row, if any
 * @param latestSubmitted the latest SUBMITTED row, if any (dormant until submit ships)
 * @param latestEmail the email row of the latest submitted version, if any
 * @param basedOnVersion the submitted version the draft is based on, or {@code null}
 */
public record DayState(Optional<Submission> draft, Optional<Submission> latestSubmitted,
                       Optional<SubmissionEmail> latestEmail, Integer basedOnVersion) {

    /**
     * Checks that every optional is present, even if empty.
     */
    public DayState {
        Objects.requireNonNull(draft, "draft");
        Objects.requireNonNull(latestSubmitted, "latestSubmitted");
        Objects.requireNonNull(latestEmail, "latestEmail");
    }

    /**
     * The day's status: DRAFT when a draft exists, otherwise SUBMITTED when a version exists,
     * otherwise NOT_STARTED.
     *
     * @return the contract's status
     */
    public uk.gov.hmcts.cp.unstructureddrafts.openapi.model.SubmissionStatus status() {
        final uk.gov.hmcts.cp.unstructureddrafts.openapi.model.SubmissionStatus status;
        if (draft.isPresent()) {
            status = uk.gov.hmcts.cp.unstructureddrafts.openapi.model.SubmissionStatus.DRAFT;
        } else if (latestSubmitted.isPresent()) {
            status = uk.gov.hmcts.cp.unstructureddrafts.openapi.model.SubmissionStatus.SUBMITTED;
        } else {
            status = uk.gov.hmcts.cp.unstructureddrafts.openapi.model.SubmissionStatus.NOT_STARTED;
        }
        return status;
    }

    /**
     * The row whose row version is the day's ETag: the draft, otherwise the latest version.
     *
     * @return the row, or empty for a day with nothing saved
     */
    public Optional<Submission> currentRow() {
        return draft.or(() -> latestSubmitted);
    }

    /**
     * The version {@code If-Match} must name: the current row's row version, or 0 for a day with
     * nothing saved.
     *
     * @return the current version
     */
    public int currentVersion() {
        return currentRow().map(Submission::getRowVersion).orElse(0);
    }
}
