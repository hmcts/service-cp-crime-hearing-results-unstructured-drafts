package uk.gov.hmcts.cp.unstructureddrafts.services;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingSnapshot;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.SubmissionContent;
import uk.gov.hmcts.cp.unstructureddrafts.exception.Dependency;
import uk.gov.hmcts.cp.unstructureddrafts.exception.DependencyFailedException;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.SubmissionState;
import uk.gov.hmcts.cp.unstructureddrafts.services.HearingCheckService.Operation;
import uk.gov.hmcts.cp.unstructureddrafts.services.mapper.SubmissionStateMapper;

/**
 * Orchestrates the operations (design 8). Opens no transaction itself: the hearing is called with no
 * database connection held, and reads and writes go through their own transactional services.
 */
@Slf4j
@Service
public class SubmissionService {

    private static final SubmissionContent NOTHING_STORED =
            new SubmissionContent(SubmissionContent.SCHEMA_VERSION, null, List.of(), List.of());

    private final HearingCheckService hearingCheckService;
    private final SubmissionQueryService submissionQueryService;
    private final SubmissionStateMapper submissionStateMapper;

    /**
     * Creates the service.
     *
     * @param hearingCheckService reads the hearing and checks trees against it
     * @param submissionQueryService reads the day
     * @param submissionStateMapper builds the response
     */
    public SubmissionService(final HearingCheckService hearingCheckService,
                             final SubmissionQueryService submissionQueryService,
                             final SubmissionStateMapper submissionStateMapper) {
        this.hearingCheckService = hearingCheckService;
        this.submissionQueryService = submissionQueryService;
        this.submissionStateMapper = submissionStateMapper;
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
}
