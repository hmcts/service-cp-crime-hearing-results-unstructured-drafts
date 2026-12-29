package uk.gov.hmcts.cp.unstructureddrafts.services;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingSnapshot;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingSnapshot.DayLocation;
import uk.gov.hmcts.cp.unstructureddrafts.domain.Submission;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.SubmissionContent;
import uk.gov.hmcts.cp.unstructureddrafts.exception.Dependency;
import uk.gov.hmcts.cp.unstructureddrafts.exception.DependencyFailedException;
import uk.gov.hmcts.cp.unstructureddrafts.exception.DraftChangedException;
import uk.gov.hmcts.cp.unstructureddrafts.exception.InvalidDraftException;
import uk.gov.hmcts.cp.unstructureddrafts.exception.RulesFailedException;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.DraftContent;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.RuleError;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.SubmissionState;
import uk.gov.hmcts.cp.unstructureddrafts.services.HearingCheckService.Operation;
import uk.gov.hmcts.cp.unstructureddrafts.services.SubmissionWriter.DraftOrigin;
import uk.gov.hmcts.cp.unstructureddrafts.services.SubmissionWriter.DraftValues;
import uk.gov.hmcts.cp.unstructureddrafts.services.mapper.DraftContentMapper;
import uk.gov.hmcts.cp.unstructureddrafts.services.mapper.SubmissionStateMapper;
import uk.gov.hmcts.cp.unstructureddrafts.util.EntityTags;

/**
 * Orchestrates the operations (design 8). Opens no transaction itself: the hearing is called with no
 * database connection held, and reads and writes go through their own transactional services.
 */
@Slf4j
@Service
public class SubmissionService {

    public static final String COURT_ROOM_MISSING_COUNTER = "unstructured_drafts.court_room.missing";
    public static final String SAVES_COUNTER = "unstructured_drafts.draft.saves";

    private static final SubmissionContent NOTHING_STORED =
            new SubmissionContent(SubmissionContent.SCHEMA_VERSION, null, List.of(), List.of());

    private final HearingCheckService hearingCheckService;
    private final SubmissionQueryService submissionQueryService;
    private final SubmissionStateMapper submissionStateMapper;
    private final DraftStructureValidator draftStructureValidator;
    private final DraftRulesValidator draftRulesValidator;
    private final ReasonForUseService reasonForUseService;
    private final DraftContentMapper draftContentMapper;
    private final SubmissionWriter submissionWriter;
    private final MeterRegistry meterRegistry;

    /**
     * Creates the service.
     *
     * @param hearingCheckService reads the hearing and checks trees against it
     * @param submissionQueryService reads the day
     * @param submissionStateMapper builds the response
     * @param draftStructureValidator the 400 structure rules of a save
     * @param draftRulesValidator the 422 business rules of a save
     * @param reasonForUseService the reason for use check
     * @param draftContentMapper the request as stored content
     * @param submissionWriter the one write of a save
     * @param meterRegistry counts saves by outcome, and saves refused for a missing court room
     */
    public SubmissionService(final HearingCheckService hearingCheckService,
                             final SubmissionQueryService submissionQueryService,
                             final SubmissionStateMapper submissionStateMapper,
                             final DraftStructureValidator draftStructureValidator,
                             final DraftRulesValidator draftRulesValidator,
                             final ReasonForUseService reasonForUseService,
                             final DraftContentMapper draftContentMapper,
                             final SubmissionWriter submissionWriter,
                             final MeterRegistry meterRegistry) {
        this.hearingCheckService = hearingCheckService;
        this.submissionQueryService = submissionQueryService;
        this.submissionStateMapper = submissionStateMapper;
        this.draftStructureValidator = draftStructureValidator;
        this.draftRulesValidator = draftRulesValidator;
        this.reasonForUseService = reasonForUseService;
        this.draftContentMapper = draftContentMapper;
        this.submissionWriter = submissionWriter;
        this.meterRegistry = meterRegistry;
    }

    /**
     * Loads the day (workflow 1, design 8.1): reads the hearing as the user, then the day, checks the
     * stored tree against the hearing and leaves out what it no longer holds. Writes nothing.
     *
     * @param hearingId the hearing
     * @param hearingDay the sitting day
     * @param userId the caller
     * @return the day's state; its draft version is the ETag
     * @throws DependencyFailedException when hearing does not know the hearing (502, ADR-004)
     */
    public SubmissionState load(final UUID hearingId, final LocalDate hearingDay, final UUID userId) {
        final HearingSnapshot hearing = hearingCheckService.hearing(hearingId, userId.toString())
                .orElseThrow(() -> {
                    log.warn("Hearing not found on load hearingId={} hearingDay={}", hearingId, hearingDay);
                    return new DependencyFailedException(Dependency.HEARING);
                });
        final DayState day = submissionQueryService.currentState(hearingId, hearingDay);
        final SubmissionContent content = day.currentRow()
                .map(row -> hearingCheckService.check(hearing, hearingDay, row.getContent(), Operation.LOAD).content())
                .orElse(NOTHING_STORED);
        return submissionStateMapper.toState(hearingId, hearingDay, day, content, hearing);
    }

    /**
     * Saves the day's draft (workflow 2, design 8.2, ADR-008): structure rules, the hearing as the
     * user, the If-Match comparison, every business rule together, the hearing check, then one write.
     * A day with only submitted versions starts a new draft from the latest (dormant, Story 5B).
     *
     * @param hearingId the hearing
     * @param hearingDay the sitting day
     * @param userId the caller
     * @param ifMatch the {@code If-Match} value as received
     * @param draft the request
     * @return the day's state after the save; its draft version is the new ETag
     */
    public SubmissionState save(final UUID hearingId, final LocalDate hearingDay, final UUID userId,
                                final String ifMatch, final DraftContent draft) {
        try {
            return saveCounted(hearingId, hearingDay, userId, ifMatch, draft);
        } catch (final InvalidDraftException exception) {
            countSave("invalid");
            throw exception;
        } catch (final DraftChangedException exception) {
            countSave("conflict");
            throw exception;
        } catch (final RulesFailedException exception) {
            countSave("rules_failed");
            throw exception;
        }
    }

    private SubmissionState saveCounted(final UUID hearingId, final LocalDate hearingDay, final UUID userId,
                                        final String ifMatch, final DraftContent draft) {
        final OptionalInt expected = EntityTags.parseIfMatch(ifMatch);
        draftStructureValidator.check(draft);
        final Optional<HearingSnapshot> hearing = hearingCheckService.hearing(hearingId, userId.toString());
        final DayState day = submissionQueryService.currentState(hearingId, hearingDay);
        checkIfMatch(expected, day);
        final ReasonForUseService.Result reason = checkRules(draft, hearing, hearingDay, day);

        final HearingSnapshot snapshot = hearing.orElseThrow();
        final SubmissionContent content = hearingCheckService
                .check(snapshot, hearingDay, draftContentMapper.toContent(draft), Operation.SAVE).content();
        final DayLocation location = courtRoom(snapshot, hearingId, hearingDay);
        final DraftValues values = new DraftValues(content, draftContentMapper.toPriority(draft.getPriority()),
                AnnouncedTimes.parse(draft.getAnnouncedTime()), draft.getReasonForUse(),
                reasonText(day, draft.getReasonForUse(), reason.reasonText()), location.courtCentreId(),
                location.courtRoomId(), userId);

        final Submission saved = write(hearingId, hearingDay, day, expected.getAsInt(), values);
        log.info("Draft saved hearingId={} hearingDay={} submissionId={} rowVersion={}", hearingId, hearingDay,
                saved.getSubmissionId(), saved.getRowVersion());
        final DayState after = new DayState(Optional.of(saved), day.latestSubmitted(), day.latestEmail(),
                basedOnVersion(day));
        return submissionStateMapper.toState(hearingId, hearingDay, after, content, snapshot);
    }

    /** S6: If-Match must name the day's current version; otherwise 409 with the current row's saver. */
    private static void checkIfMatch(final OptionalInt expected, final DayState day) {
        if (expected.isEmpty() || expected.getAsInt() != day.currentVersion()) {
            throw day.currentRow()
                    .map(current -> new DraftChangedException(current.getUpdatedBy(), current.getUpdatedAt()))
                    .orElseGet(DraftChangedException::new);
        }
    }

    /** S7, S8: every business rule together, one 422 listing them all; returns the reason check. */
    private ReasonForUseService.Result checkRules(final DraftContent draft, final Optional<HearingSnapshot> hearing,
                                                  final LocalDate hearingDay, final DayState day) {
        final ReasonForUseService.Result reason = reasonForUseService.check(draft.getReasonForUse());
        final List<RuleError> errors = new ArrayList<>(
                draftRulesValidator.errors(draft, hearing, hearingDay, day.currentRow().isEmpty()));
        reason.error().ifPresent(errors::add);
        if (!errors.isEmpty()) {
            throw new RulesFailedException(errors);
        }
        return reason;
    }

    /**
     * S11: the one write. Updates the day's draft; otherwise inserts one, from the latest version
     * when the day has only submitted versions (Story 5B), else as a first save.
     */
    private Submission write(final UUID hearingId, final LocalDate hearingDay, final DayState day,
                             final int expectedVersion, final DraftValues values) {
        final Submission saved;
        if (day.draft().isPresent()) {
            saved = submissionWriter.updateDraft(hearingId, hearingDay, expectedVersion, values);
            countSave("updated");
        } else {
            saved = submissionWriter.insertDraft(hearingId, hearingDay, origin(day), values);
            countSave("created");
        }
        return saved;
    }

    /** Where a new draft starts: the latest version (same submission, row version + 1), or nothing. */
    private static DraftOrigin origin(final DayState day) {
        return day.latestSubmitted()
                .map(latest -> new DraftOrigin(latest.getSubmissionId(), latest.getId(), latest.getRowVersion() + 1))
                .orElseGet(DraftOrigin::firstSave);
    }

    /** The version the saved draft is based on: the draft's own, else the latest version's, else none. */
    private static Integer basedOnVersion(final DayState day) {
        return day.draft().isPresent()
                ? day.basedOnVersion()
                : day.latestSubmitted().map(Submission::getSubmissionVersion).orElse(null);
    }

    /** One save by outcome (design 17): created, updated, conflict, rules_failed or invalid. */
    private void countSave(final String outcome) {
        meterRegistry.counter(SAVES_COUNTER, "outcome", outcome).increment();
    }

    /** The day's court centre and room (ADR-005); a save without them is refused, 502. */
    private DayLocation courtRoom(final HearingSnapshot hearing, final UUID hearingId, final LocalDate hearingDay) {
        final DayLocation location = hearing.sittingDays().get(hearingDay);
        if (location.courtCentreId() == null || location.courtRoomId() == null) {
            log.warn("Court centre or room missing on save hearingId={} hearingDay={}", hearingId, hearingDay);
            meterRegistry.counter(COURT_ROOM_MISSING_COUNTER).increment();
            throw new DependencyFailedException(Dependency.HEARING);
        }
        return location;
    }

    /**
     * The reason wording to store: the stored row's when the code is unchanged (a draft, or the
     * latest version a new draft starts from, ADR-013), otherwise what the reason check returned.
     */
    private static String reasonText(final DayState day, final String reasonForUse, final String checkedText) {
        return day.currentRow()
                .filter(row -> reasonForUse.equals(row.getReasonForUse()))
                .map(Submission::getReasonForUseText)
                .orElse(checkedText);
    }
}
