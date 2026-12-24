package uk.gov.hmcts.cp.unstructureddrafts.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;
import java.util.UUID;

/**
 * The key of {@code submission_email}: one row per submitted version, as
 * ({@code submission_id}, {@code submission_version}).
 *
 * @param submissionId the submission (hearing sitting day)
 * @param submissionVersion the submitted version
 */
@Embeddable
public record SubmissionEmailId(
        @Column(name = "submission_id", nullable = false, updatable = false) UUID submissionId,
        @Column(name = "submission_version", nullable = false, updatable = false) Integer submissionVersion)
        implements Serializable {
}
