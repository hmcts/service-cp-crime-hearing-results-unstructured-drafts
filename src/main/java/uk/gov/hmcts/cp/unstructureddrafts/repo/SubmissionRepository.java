package uk.gov.hmcts.cp.unstructureddrafts.repo;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import uk.gov.hmcts.cp.unstructureddrafts.domain.Submission;
import uk.gov.hmcts.cp.unstructureddrafts.domain.SubmissionStatus;

/**
 * The {@code submission} rows (design 5.3). Writes go through
 * {@link uk.gov.hmcts.cp.unstructureddrafts.services.SubmissionWriter} only.
 */
public interface SubmissionRepository extends JpaRepository<Submission, UUID> {

    /**
     * Finds the day's row in a status; with {@code DRAFT}, the day's draft (at most one,
     * {@code ux_sub_one_draft_per_hearing_day}).
     *
     * @param hearingId the hearing
     * @param hearingDay the sitting day
     * @param status the status
     * @return the row, if any
     */
    Optional<Submission> findByHearingIdAndHearingDayAndStatus(UUID hearingId, LocalDate hearingDay,
                                                               SubmissionStatus status);

    /**
     * Finds the day's row in a status with the highest version; with {@code SUBMITTED}, the latest
     * submitted version.
     *
     * @param hearingId the hearing
     * @param hearingDay the sitting day
     * @param status the status
     * @return the row, if any
     */
    Optional<Submission> findFirstByHearingIdAndHearingDayAndStatusOrderBySubmissionVersionDesc(
            UUID hearingId, LocalDate hearingDay, SubmissionStatus status);

    /**
     * Reads the submitted version number of a row, for a draft's {@code basedOnVersion}.
     *
     * @param id the row ID
     * @return the version, if the row exists and has one
     */
    @Query("select s.submissionVersion from Submission s where s.id = :id")
    Optional<Integer> findSubmissionVersionById(@Param("id") UUID id);
}
