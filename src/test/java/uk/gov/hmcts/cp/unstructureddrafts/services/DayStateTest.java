package uk.gov.hmcts.cp.unstructureddrafts.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import uk.gov.hmcts.cp.unstructureddrafts.domain.Submission;
import uk.gov.hmcts.cp.unstructureddrafts.domain.SubmissionStatus;

/**
 * TS-212: a day's status and current version follow from which rows it has.
 */
class DayStateTest {

    @ParameterizedTest
    @CsvSource(nullValues = "-", value = {
        "-, -, NOT_STARTED, 0",
        "3, -, DRAFT,       3",
        "-, 6, SUBMITTED,   6",
        "7, 6, DRAFT,       7"})
    void status_eachCombination_should_deriveStatusAndVersion(final Integer draftRowVersion,
                                                              final Integer submittedRowVersion,
                                                              final String expectedStatus,
                                                              final int expectedVersion) {
        final Optional<Submission> draft = Optional.ofNullable(draftRowVersion)
                .map(rowVersion -> row(SubmissionStatus.DRAFT, rowVersion));
        final Optional<Submission> submitted = Optional.ofNullable(submittedRowVersion)
                .map(rowVersion -> row(SubmissionStatus.SUBMITTED, rowVersion));

        final DayState state = new DayState(draft, submitted, Optional.empty(), null);

        assertThat(state.status().name()).isEqualTo(expectedStatus);
        assertThat(state.currentVersion()).isEqualTo(expectedVersion);
        assertThat(state.currentRow()).isEqualTo(draft.or(() -> submitted));
    }

    private static Submission row(final SubmissionStatus status, final int rowVersion) {
        final Submission submission = new Submission();
        submission.setId(UUID.randomUUID());
        submission.setStatus(status);
        submission.setRowVersion(rowVersion);
        submission.setUpdatedBy(UUID.randomUUID());
        submission.setUpdatedAt(Instant.parse("2026-12-01T10:00:00Z"));
        return submission;
    }
}
