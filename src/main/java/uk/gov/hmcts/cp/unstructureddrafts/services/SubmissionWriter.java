package uk.gov.hmcts.cp.unstructureddrafts.services;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import uk.gov.hmcts.cp.unstructureddrafts.domain.Submission;
import uk.gov.hmcts.cp.unstructureddrafts.domain.SubmissionPriority;
import uk.gov.hmcts.cp.unstructureddrafts.domain.SubmissionStatus;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.SubmissionContent;
import uk.gov.hmcts.cp.unstructureddrafts.exception.DraftChangedException;
import uk.gov.hmcts.cp.unstructureddrafts.repo.SubmissionRepository;

/**
 * The only write path for draft rows: one short transaction per save, with no HTTP call inside it
 * (ADR-010, design 5.4, 13).
 *
 * <ul>
 *   <li>{@link #insertDraft} persists a new DRAFT row (never merges it) and flushes, so the
 *   one-draft unique indexes are checked inside the transaction. It then reads the day's latest
 *   SUBMITTED row again and rolls back unless it is still the one the save was based on (none for a
 *   first save): a save and a submit by someone else between the caller's read and this write leave
 *   no DRAFT row for the indexes to refuse. The re-check comes after the flush so the new row
 *   already holds the one-draft slot: a later draft insert waits on it, and a submit in progress
 *   (which turns a DRAFT row into SUBMITTED) makes the insert wait until it commits, so the
 *   re-check (a new snapshot per statement under READ COMMITTED) sees it. Submit needs no part in
 *   this.</li>
 *   <li>{@link #updateDraft} loads the day's DRAFT row as a managed entity, compares its row
 *   version with the one expected, applies the values and flushes; Hibernate's
 *   {@code UPDATE ... WHERE id = ? AND row_version = ?} catches a save that committed in between.
 *   A SUBMITTED row is never loaded, so never changed (FR-017).</li>
 * </ul>
 *
 * <p>A lost race becomes {@link DraftChangedException} with the current row's saver, read again
 * after the failed transaction has rolled back (FR-012, FR-014): a stale expected version, an
 * optimistic lock failure, or a violation of {@code ux_sub_one_draft_per_hearing_day} or
 * {@code ux_sub_one_draft_per_submission}. Any other constraint violation is rethrown (500). The
 * transaction is programmatic so that this translation, and the read it needs, happen outside it.
 * {@code updated_at} is the clock's time truncated to microseconds, as Postgres stores it.</p>
 */
@Service
public class SubmissionWriter {

    private static final Set<String> ONE_DRAFT_INDEXES =
            Set.of("ux_sub_one_draft_per_hearing_day", "ux_sub_one_draft_per_submission");

    private final SubmissionRepository submissionRepository;
    private final SubmissionQueryService submissionQueryService;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    /**
     * Creates the writer.
     *
     * @param submissionRepository the submission rows
     * @param submissionQueryService reads the winner after a lost race
     * @param transactionManager the JPA transaction manager
     * @param clock the clock {@code updated_at} is read from
     */
    public SubmissionWriter(final SubmissionRepository submissionRepository,
                            final SubmissionQueryService submissionQueryService,
                            final PlatformTransactionManager transactionManager,
                            final Clock clock) {
        this.submissionRepository = submissionRepository;
        this.submissionQueryService = submissionQueryService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    /**
     * Persists a new DRAFT row for the day (a first save, design 5.4).
     *
     * @param hearingId the hearing
     * @param hearingDay the sitting day
     * @param origin the submission ID, base version and row version of the new row
     * @param values what the user saved
     * @return the stored row
     * @throws DraftChangedException when the day (or the submission) already has a draft, or a version
     *     was submitted since the caller read the day
     */
    public Submission insertDraft(final UUID hearingId, final LocalDate hearingDay, final DraftOrigin origin,
                                  final DraftValues values) {
        final Submission draft = new Submission();
        draft.setId(UUID.randomUUID());
        draft.setSubmissionId(origin.submissionId());
        draft.setHearingId(hearingId);
        draft.setHearingDay(hearingDay);
        draft.setStatus(SubmissionStatus.DRAFT);
        draft.setBasedOnId(origin.basedOnId());
        draft.setRowVersion(origin.rowVersion());
        apply(values, draft);
        try {
            final Optional<Submission> stored = transactionTemplate.execute(status -> {
                final Submission saved = submissionRepository.saveAndFlush(draft);
                if (latestSubmittedId(hearingId, hearingDay).equals(Optional.ofNullable(origin.basedOnId()))) {
                    return Optional.of(saved);
                }
                status.setRollbackOnly();
                return Optional.empty();
            });
            return stored.orElseThrow(() -> conflict(hearingId, hearingDay));
        } catch (final DataIntegrityViolationException exception) {
            if (violatesOneDraftIndex(exception)) {
                throw conflict(hearingId, hearingDay);
            }
            throw exception;
        }
    }

    /**
     * Updates the day's DRAFT row if its row version is the one expected (a later save).
     *
     * @param hearingId the hearing
     * @param hearingDay the sitting day
     * @param expectedRowVersion the row version the caller's {@code If-Match} named
     * @param values what the user saved
     * @return the stored row, with its new row version
     * @throws DraftChangedException when the day has no draft, or another save changed it first
     */
    public Submission updateDraft(final UUID hearingId, final LocalDate hearingDay, final int expectedRowVersion,
                                  final DraftValues values) {
        try {
            return transactionTemplate.execute(status -> {
                final Submission draft = submissionRepository
                        .findByHearingIdAndHearingDayAndStatus(hearingId, hearingDay, SubmissionStatus.DRAFT)
                        .filter(found -> found.getRowVersion() == expectedRowVersion)
                        .orElseThrow(() -> conflict(hearingId, hearingDay));
                apply(values, draft);
                submissionRepository.flush();
                return draft;
            });
        } catch (final ObjectOptimisticLockingFailureException exception) {
            throw conflict(hearingId, hearingDay);
        }
    }

    private Optional<UUID> latestSubmittedId(final UUID hearingId, final LocalDate hearingDay) {
        return submissionRepository.findFirstByHearingIdAndHearingDayAndStatusOrderBySubmissionVersionDesc(
                hearingId, hearingDay, SubmissionStatus.SUBMITTED).map(Submission::getId);
    }

    private void apply(final DraftValues values, final Submission draft) {
        draft.setContent(values.content());
        draft.setPriority(values.priority());
        draft.setAnnouncedTime(values.announcedTime());
        draft.setReasonForUse(values.reasonForUse());
        draft.setReasonForUseText(values.reasonForUseText());
        draft.setCourtCentreId(values.courtCentreId());
        draft.setCourtRoomId(values.courtRoomId());
        draft.setUpdatedBy(values.updatedBy());
        draft.setUpdatedAt(now());
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private DraftChangedException conflict(final UUID hearingId, final LocalDate hearingDay) {
        return submissionQueryService.currentState(hearingId, hearingDay).currentRow()
                .map(current -> new DraftChangedException(current.getUpdatedBy(), current.getUpdatedAt()))
                .orElseGet(DraftChangedException::new);
    }

    private static boolean violatesOneDraftIndex(final Throwable exception) {
        boolean found = false;
        for (Throwable cause = exception; cause != null && !found; cause = cause.getCause()) {
            found = cause instanceof ConstraintViolationException violation
                    && ONE_DRAFT_INDEXES.contains(violation.getConstraintName());
        }
        return found;
    }

    /**
     * Where a new DRAFT row comes from.
     *
     * <p>A first save of a day uses {@link #firstSave()}. A first save after a submit (dormant,
     * Story 5B) takes the latest version's submission ID, that version's row ID as base, and its row
     * version plus one, so the ETag never goes back (ADR-010, ADR-013).</p>
     *
     * @param submissionId the submission ID of the new row
     * @param basedOnId the row ID of the version it is based on, or {@code null}
     * @param rowVersion the row version to store
     */
    public record DraftOrigin(UUID submissionId, UUID basedOnId, int rowVersion) {

        /**
         * A first save of a day: a new submission ID, no base version, row version 1.
         *
         * @return the origin
         */
        public static DraftOrigin firstSave() {
            return new DraftOrigin(UUID.randomUUID(), null, 1);
        }
    }

    /**
     * The values a save writes, already checked and filtered by the caller. {@link #toString()}
     * leaves out the reason wording; the content prints IDs only.
     *
     * @param content what the user entered (the typed columns below are copies)
     * @param priority the priority, or {@code null}
     * @param announcedTime the typed copy of {@code content.announcedTime}, or {@code null}
     * @param reasonForUse the reason code, or {@code null}
     * @param reasonForUseText the reason wording, or {@code null}
     * @param courtCentreId the court centre of the sitting day
     * @param courtRoomId the court room of the sitting day
     * @param updatedBy the user ID of the caller
     */
    public record DraftValues(SubmissionContent content, SubmissionPriority priority, LocalTime announcedTime,
                              String reasonForUse, String reasonForUseText, UUID courtCentreId, UUID courtRoomId,
                              UUID updatedBy) {

        @Override
        public String toString() {
            return "DraftValues[content=" + content + ", priority=" + priority + ", reasonForUse=" + reasonForUse
                    + ", courtCentreId=" + courtCentreId + ", courtRoomId=" + courtRoomId
                    + ", updatedBy=" + updatedBy + "]";
        }
    }
}
