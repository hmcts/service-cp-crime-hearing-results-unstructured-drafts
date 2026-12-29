package uk.gov.hmcts.cp.unstructureddrafts.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.DAY;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.HEARING;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingSnapshot;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.mapper.HearingDtoMapper;
import uk.gov.hmcts.cp.unstructureddrafts.domain.Submission;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.SubmissionContent;
import uk.gov.hmcts.cp.unstructureddrafts.exception.DependencyFailedException;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.SubmissionState;
import uk.gov.hmcts.cp.unstructureddrafts.services.HearingCheckService.Operation;
import uk.gov.hmcts.cp.unstructureddrafts.services.HearingCheckService.Result;
import uk.gov.hmcts.cp.unstructureddrafts.services.mapper.SubmissionStateMapper;
import uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture;

class SubmissionServiceTest {

    private static final UUID USER = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final HearingSnapshot HEARING_SNAPSHOT =
            new HearingDtoMapper().toSnapshot(HearingFixture.response().hearing());
    private static final SubmissionContent STORED = new SubmissionContent(1, "10:30", List.of(), List.of());
    private static final SubmissionContent CHECKED = new SubmissionContent(1, "10:31", List.of(), List.of());
    private static final SubmissionState STATE = new SubmissionState();

    private final HearingCheckService hearingCheckService = mock(HearingCheckService.class);
    private final SubmissionQueryService queryService = mock(SubmissionQueryService.class);
    private final SubmissionStateMapper mapper = mock(SubmissionStateMapper.class);
    private final SubmissionService service = new SubmissionService(hearingCheckService, queryService, mapper);

    @Test
    void load_hearingNotFound_should_throwFailedBeforeReadingTheDatabase() {
        when(hearingCheckService.hearing(HEARING, USER.toString())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.load(HEARING, DAY, USER)).isInstanceOf(DependencyFailedException.class);
        verifyNoInteractions(queryService, mapper);
    }

    @Test
    void load_nothingStored_should_mapAnEmptyTreeWithoutChecking() {
        final DayState day = new DayState(Optional.empty(), Optional.empty(), Optional.empty(), null);
        when(hearingCheckService.hearing(HEARING, USER.toString())).thenReturn(Optional.of(HEARING_SNAPSHOT));
        when(queryService.currentState(HEARING, DAY)).thenReturn(day);
        when(mapper.toState(any(), any(), any(), any(), any())).thenReturn(STATE);

        assertThat(service.load(HEARING, DAY, USER)).isSameAs(STATE);

        verify(hearingCheckService, never()).check(any(), any(), any(), any());
        verify(mapper).toState(HEARING, DAY, day, new SubmissionContent(1, null, List.of(), List.of()),
                HEARING_SNAPSHOT);
    }

    @Test
    void load_draftStored_should_readHearingThenDayThenCheckTheStoredTree() {
        final Submission draft = new Submission();
        draft.setContent(STORED);
        final DayState day = new DayState(Optional.of(draft), Optional.empty(), Optional.empty(), null);
        when(hearingCheckService.hearing(HEARING, USER.toString())).thenReturn(Optional.of(HEARING_SNAPSHOT));
        when(queryService.currentState(HEARING, DAY)).thenReturn(day);
        when(hearingCheckService.check(HEARING_SNAPSHOT, DAY, STORED, Operation.LOAD))
                .thenReturn(new Result(CHECKED, Map.of()));
        when(mapper.toState(HEARING, DAY, day, CHECKED, HEARING_SNAPSHOT)).thenReturn(STATE);

        assertThat(service.load(HEARING, DAY, USER)).isSameAs(STATE);

        final InOrder order = inOrder(hearingCheckService, queryService);
        order.verify(hearingCheckService).hearing(HEARING, USER.toString());
        order.verify(queryService).currentState(HEARING, DAY);
        order.verify(hearingCheckService).check(HEARING_SNAPSHOT, DAY, STORED, Operation.LOAD);
    }
}
