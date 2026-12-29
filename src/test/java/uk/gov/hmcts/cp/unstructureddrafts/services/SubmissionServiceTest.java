package uk.gov.hmcts.cp.unstructureddrafts.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_1;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_1_DEFENDANT;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_1_OFFENCE;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.COURT_CENTRE;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.COURT_ROOM;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.DAY;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.HEARING;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingSnapshot;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.mapper.HearingDtoMapper;
import uk.gov.hmcts.cp.unstructureddrafts.domain.Submission;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.SubmissionContent;
import uk.gov.hmcts.cp.unstructureddrafts.exception.DependencyFailedException;
import uk.gov.hmcts.cp.unstructureddrafts.exception.DraftChangedException;
import uk.gov.hmcts.cp.unstructureddrafts.exception.InvalidDraftException;
import uk.gov.hmcts.cp.unstructureddrafts.exception.RulesFailedException;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.DraftContent;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ResultCase;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ResultDefendant;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ResultOffence;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.RuleError;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.SubmissionState;
import uk.gov.hmcts.cp.unstructureddrafts.services.HearingCheckService.Operation;
import uk.gov.hmcts.cp.unstructureddrafts.services.HearingCheckService.Result;
import uk.gov.hmcts.cp.unstructureddrafts.services.SubmissionWriter.DraftOrigin;
import uk.gov.hmcts.cp.unstructureddrafts.services.SubmissionWriter.DraftValues;
import uk.gov.hmcts.cp.unstructureddrafts.services.mapper.DraftContentMapperImpl;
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
    private final SubmissionWriter writer = mock(SubmissionWriter.class);
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final SubmissionService service = new SubmissionService(hearingCheckService, queryService, mapper,
            new DraftStructureValidator(), new DraftRulesValidator(), new ReasonForUseService(),
            new DraftContentMapperImpl(), writer, meterRegistry);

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

    @Test
    void save_brokenStructure_should_throwInvalidBeforeCallingHearing() {
        final DraftContent empty = DraftContent.builder().reasonForUse("TESTING").build();

        assertThatThrownBy(() -> service.save(HEARING, DAY, USER, "\"0\"", empty))
                .isInstanceOf(InvalidDraftException.class);
        verifyNoInteractions(hearingCheckService, queryService, writer);
    }

    @Test
    void save_staleIfMatch_should_throwConflictWithTheSaverBeforeAnyRule() {
        final Submission draft = row(4, "TESTING", null);
        given(new DayState(Optional.of(draft), Optional.empty(), Optional.empty(), null), Optional.empty());

        assertThatThrownBy(() -> service.save(HEARING, DAY, USER, "\"3\"", request(null)))
                .isInstanceOfSatisfying(DraftChangedException.class, conflict -> assertThat(conflict)
                        .hasFieldOrPropertyWithValue("updatedBy", draft.getUpdatedBy()));
        verifyNoInteractions(writer);
    }

    @Test
    void save_ifMatchNotZeroOnEmptyDay_should_throwConflictWithoutSaver() {
        given(empty(), Optional.of(HEARING_SNAPSHOT));

        assertThatThrownBy(() -> service.save(HEARING, DAY, USER, "W/\"0\"", request("TESTING")))
                .isInstanceOfSatisfying(DraftChangedException.class, conflict -> assertThat(conflict)
                        .hasFieldOrPropertyWithValue("updatedBy", null));
    }

    @Test
    void save_hearingNotFoundAndNoReason_should_throwBothRulesTogetherAndWriteNothing() {
        given(empty(), Optional.empty());

        assertThatThrownBy(() -> service.save(HEARING, DAY, USER, "0", request(" ")))
                .isInstanceOfSatisfying(RulesFailedException.class, failed -> assertThat(failed.getErrors())
                        .extracting(RuleError::getCode).containsExactly("HEARING_DAY_NOT_FOUND", "REASON_REQUIRED"));
        verifyNoInteractions(writer);
    }

    @Test
    void save_firstSave_should_checkTheTreeAndInsertVersion1WithTheDaysCourtRoom() {
        given(empty(), Optional.of(HEARING_SNAPSHOT));
        final Submission saved = row(1, "TESTING", null);
        when(writer.insertDraft(eq(HEARING), eq(DAY), any(), any())).thenReturn(saved);

        assertThat(service.save(HEARING, DAY, USER, "\"0\"", request("TESTING"))).isSameAs(STATE);

        final ArgumentCaptor<DraftOrigin> origin = ArgumentCaptor.forClass(DraftOrigin.class);
        final ArgumentCaptor<DraftValues> values = ArgumentCaptor.forClass(DraftValues.class);
        verify(writer).insertDraft(eq(HEARING), eq(DAY), origin.capture(), values.capture());
        assertThat(origin.getValue().basedOnId()).isNull();
        assertThat(origin.getValue().rowVersion()).isEqualTo(1);
        assertThat(values.getValue().announcedTime()).isEqualTo(LocalTime.of(10, 45));
        assertThat(values.getValue().courtCentreId()).isEqualTo(COURT_CENTRE);
        assertThat(values.getValue().courtRoomId()).isEqualTo(COURT_ROOM);
        assertThat(values.getValue().reasonForUseText()).isNull();
        assertThat(values.getValue().updatedBy()).isEqualTo(USER);
        verify(hearingCheckService).check(eq(HEARING_SNAPSHOT), eq(DAY), any(), eq(Operation.SAVE));
        verify(mapper).toState(eq(HEARING), eq(DAY), eq(new DayState(Optional.of(saved), Optional.empty(),
                Optional.empty(), null)), any(), eq(HEARING_SNAPSHOT));
    }

    @Test
    void save_laterSaveWithTheSameReason_should_updateTheDraftKeepingItsWording() {
        final Submission draft = row(4, "TESTING", "SYNTH-WORDING");
        given(new DayState(Optional.of(draft), Optional.empty(), Optional.empty(), 2), Optional.of(HEARING_SNAPSHOT));
        when(writer.updateDraft(eq(HEARING), eq(DAY), eq(4), any())).thenReturn(row(5, "TESTING", null));

        service.save(HEARING, DAY, USER, "\"4\"", request("TESTING"));

        final ArgumentCaptor<DraftValues> values = ArgumentCaptor.forClass(DraftValues.class);
        verify(writer).updateDraft(eq(HEARING), eq(DAY), eq(4), values.capture());
        assertThat(values.getValue().reasonForUseText()).isEqualTo("SYNTH-WORDING");
        verify(writer, never()).insertDraft(any(), any(), any(), any());
    }

    @Test
    void save_firstSaveAfterSubmit_should_insertFromTheLatestVersionWithRowVersionPlusOne() {
        final Submission latest = row(6, "OTHER", "SYNTH-WORDING");
        latest.setSubmissionVersion(2);
        given(new DayState(Optional.empty(), Optional.of(latest), Optional.empty(), null),
                Optional.of(HEARING_SNAPSHOT));
        when(writer.insertDraft(eq(HEARING), eq(DAY), any(), any())).thenReturn(row(7, "TESTING", null));

        service.save(HEARING, DAY, USER, "\"6\"", request("TESTING"));

        final ArgumentCaptor<DraftValues> values = ArgumentCaptor.forClass(DraftValues.class);
        verify(writer).insertDraft(eq(HEARING), eq(DAY),
                eq(new DraftOrigin(latest.getSubmissionId(), latest.getId(), 7)), values.capture());
        assertThat(values.getValue().reasonForUseText()).isNull();
        verify(writer, never()).updateDraft(any(), any(), anyInt(), any());
    }

    @Test
    void save_dayWithoutCourtRoom_should_throwFailedCountAndWriteNothing() {
        final HearingSnapshot noRoom = new HearingSnapshot(HEARING, true,
                Map.of(DAY, new HearingSnapshot.DayLocation(COURT_CENTRE, null)), HEARING_SNAPSHOT.cases(),
                HEARING_SNAPSHOT.applications(), Map.of());
        given(empty(), Optional.of(noRoom));

        assertThatThrownBy(() -> service.save(HEARING, DAY, USER, "0", request("TESTING")))
                .isInstanceOf(DependencyFailedException.class);
        assertThat(meterRegistry.counter(SubmissionService.COURT_ROOM_MISSING_COUNTER).count()).isEqualTo(1);
        verifyNoInteractions(writer);
    }

    private void given(final DayState day, final Optional<HearingSnapshot> hearing) {
        when(hearingCheckService.hearing(HEARING, USER.toString())).thenReturn(hearing);
        when(queryService.currentState(HEARING, DAY)).thenReturn(day);
        when(hearingCheckService.check(any(), any(), any(), any()))
                .thenAnswer(call -> new Result(call.getArgument(2), Map.of()));
        when(mapper.toState(any(), any(), any(), any(), any())).thenReturn(STATE);
    }

    private static DayState empty() {
        return new DayState(Optional.empty(), Optional.empty(), Optional.empty(), null);
    }

    private static Submission row(final int rowVersion, final String reasonForUse, final String reasonForUseText) {
        final Submission row = new Submission();
        row.setId(UUID.randomUUID());
        row.setSubmissionId(UUID.randomUUID());
        row.setRowVersion(rowVersion);
        row.setReasonForUse(reasonForUse);
        row.setReasonForUseText(reasonForUseText);
        row.setUpdatedBy(UUID.randomUUID());
        row.setUpdatedAt(Instant.parse("2026-12-01T09:00:00Z"));
        return row;
    }

    private static DraftContent request(final String reasonForUse) {
        return DraftContent.builder().reasonForUse(reasonForUse).announcedTime("10:45")
                .cases(List.of(ResultCase.builder().caseId(CASE_1).defendants(List.of(ResultDefendant.builder()
                        .defendantId(CASE_1_DEFENDANT).selected(true).offences(List.of(ResultOffence.builder()
                                .offenceId(CASE_1_OFFENCE).number("1").title("SYNTH-TITLE").text("SYNTH-TEXT")
                                .build())).build())).build()))
                .applications(List.of()).build();
    }
}
