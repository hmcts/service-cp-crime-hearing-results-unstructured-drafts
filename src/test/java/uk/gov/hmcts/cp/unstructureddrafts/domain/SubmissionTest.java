package uk.gov.hmcts.cp.unstructureddrafts.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * TS-203 (ADR-010), unit half: a new {@link Submission} reports itself new, so Spring Data persists
 * it rather than merging it; once persisted or loaded it no longer does.
 */
class SubmissionTest {

    @Test
    void isNew_newAndLoaded_should_reportPersistState() {
        final Submission submission = new Submission();
        submission.setId(UUID.randomUUID());
        submission.setRowVersion(1);

        assertThat(submission.isNew()).isTrue();

        submission.markPersisted();

        assertThat(submission.isNew()).isFalse();
    }

    @Test
    void print_submission_should_showIdsOnly() {
        final Submission submission = new Submission();
        submission.setId(UUID.fromString("5e440000-0000-4000-8000-0000000000a1"));
        submission.setReasonForUseText("SYNTH-REASON-TEXT");

        assertThat(submission.toString()).contains("5e440000-0000-4000-8000-0000000000a1")
                .doesNotContain("SYNTH-REASON-TEXT");
    }
}
