package uk.gov.hmcts.cp.unstructureddrafts.services;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.hmcts.cp.unstructureddrafts.domain.Submission;
import uk.gov.hmcts.cp.unstructureddrafts.domain.SubmissionEmail;
import uk.gov.hmcts.cp.unstructureddrafts.domain.SubmissionEmailId;
import uk.gov.hmcts.cp.unstructureddrafts.domain.SubmissionStatus;
import uk.gov.hmcts.cp.unstructureddrafts.repo.SubmissionEmailRepository;
import uk.gov.hmcts.cp.unstructureddrafts.repo.SubmissionRepository;

/**
 * Reads what is stored for a hearing sitting day, in one short read-only transaction (design 5.3,
 * 13). Callers make their HTTP calls outside it.
 */
@Service
public class SubmissionQueryService {

    private final SubmissionRepository submissionRepository;
    private final SubmissionEmailRepository submissionEmailRepository;

    /**
     * Creates the service.
     *
     * @param submissionRepository the submission rows
     * @param submissionEmailRepository the email rows
     */
    public SubmissionQueryService(final SubmissionRepository submissionRepository,
                                  final SubmissionEmailRepository submissionEmailRepository) {
        this.submissionRepository = submissionRepository;
        this.submissionEmailRepository = submissionEmailRepository;
    }

    /**
     * Reads the day's draft, its latest submitted version with that version's email, and the
     * version the draft is based on.
     *
     * @param hearingId the hearing
     * @param hearingDay the sitting day
     * @return the day's state
     */
    @Transactional(readOnly = true)
    public DayState currentState(final UUID hearingId, final LocalDate hearingDay) {
        final Optional<Submission> draft = submissionRepository
                .findByHearingIdAndHearingDayAndStatus(hearingId, hearingDay, SubmissionStatus.DRAFT);
        final Optional<Submission> latestSubmitted = submissionRepository
                .findFirstByHearingIdAndHearingDayAndStatusOrderBySubmissionVersionDesc(
                        hearingId, hearingDay, SubmissionStatus.SUBMITTED);
        final Optional<SubmissionEmail> latestEmail = latestSubmitted.flatMap(latest ->
                submissionEmailRepository.findById(
                        new SubmissionEmailId(latest.getSubmissionId(), latest.getSubmissionVersion())));
        final Integer basedOnVersion = draft
                .map(Submission::getBasedOnId)
                .flatMap(submissionRepository::findSubmissionVersionById)
                .orElse(null);
        return new DayState(draft, latestSubmitted, latestEmail, basedOnVersion);
    }
}
