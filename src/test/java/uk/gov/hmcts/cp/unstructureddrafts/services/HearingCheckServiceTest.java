package uk.gov.hmcts.cp.unstructureddrafts.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.BREACH_APPLICATION;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_1;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_1_DEFENDANT;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_1_OFFENCE;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_2;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_2_DEFENDANT_A;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_2_DEFENDANT_A_OFFENCE;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_2_DEFENDANT_B;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_2_DEFENDANT_B_OFFENCE;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_3;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_3_DEFENDANT;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_3_OFFENCE;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.DAY;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.HEARING;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.MASTER_DEFENDANT_1;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.OTHER_APPLICATION;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.HearingClient;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingSnapshot;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.mapper.HearingDtoMapper;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.ContentApplication;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.ContentCase;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.ContentDefendant;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.ContentOffence;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.SubmissionContent;
import uk.gov.hmcts.cp.unstructureddrafts.services.HearingCheckService.Kind;
import uk.gov.hmcts.cp.unstructureddrafts.services.HearingCheckService.Operation;
import uk.gov.hmcts.cp.unstructureddrafts.services.HearingCheckService.Result;
import uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture;

/**
 * The hearing check (design 9) against the sample hearing ({@link HearingFixture}).
 */
class HearingCheckServiceTest {

    private static final String USER = "11111111-1111-4111-8111-111111111111";
    private static final UUID UNKNOWN = UUID.fromString("0e000000-0000-4000-8000-0000000000ff");
    private static final HearingSnapshot SNAPSHOT =
            new HearingDtoMapper().toSnapshot(HearingFixture.response().hearing());

    private final HearingClient hearingClient = mock(HearingClient.class);
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final HearingCheckService service = new HearingCheckService(hearingClient, meterRegistry);
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

    @BeforeEach
    void setUp() {
        logs.start();
        logger().addAppender(logs);
    }

    @AfterEach
    void tearDown() {
        logger().detachAppender(logs);
    }

    @Test
    void check_treeAsInHearing_should_keepEverything() {
        final SubmissionContent tree = content(List.of(case1(), case2(), case3()),
                List.of(breach(offence(CASE_3_OFFENCE)), other()));

        final Result result = check(tree);

        assertThat(result.content()).isEqualTo(tree);
        assertThat(result.removals()).isEmpty();
        verifyNoInteractions(hearingClient);
    }

    @Test
    void check_subsetOfHearing_should_addNothing() {
        final SubmissionContent tree = content(List.of(
                kase(CASE_2, defendant(CASE_2_DEFENDANT_A, true, offence(CASE_2_DEFENDANT_A_OFFENCE)))), List.of());

        assertThat(check(tree).content()).isEqualTo(tree);
    }

    @Test
    void read_hearingFound_should_returnTheClientsSnapshot() {
        when(hearingClient.getHearing(HEARING, USER)).thenReturn(Optional.of(SNAPSHOT));

        assertThat(service.hearing(HEARING, USER)).containsSame(SNAPSHOT);
    }

    @Test
    void read_hearingNotFound_should_returnEmpty() {
        when(hearingClient.getHearing(HEARING, USER)).thenReturn(Optional.empty());

        assertThat(service.hearing(HEARING, USER)).isEmpty();
    }

    @Test
    void check_caseNotInHearing_should_removeItWithEverythingUnderIt() {
        final Result result = check(content(List.of(
                kase(UNKNOWN, defendant(CASE_1_DEFENDANT, true, offence(CASE_1_OFFENCE))), case2()), List.of()));

        assertThat(result.content().cases()).containsExactly(case2());
        assertThat(result.removals()).isEqualTo(Map.of(Kind.CASE, 1));
    }

    @Test
    void check_defendantOnlyOnAnotherCase_should_beRemovedFromThisCase() {
        final Result result = check(content(List.of(kase(CASE_2,
                defendant(CASE_2_DEFENDANT_A, true, offence(CASE_2_DEFENDANT_A_OFFENCE)),
                defendant(CASE_3_DEFENDANT, true, offence(CASE_3_OFFENCE)))), List.of()));

        assertThat(result.content().cases()).containsExactly(kase(CASE_2,
                defendant(CASE_2_DEFENDANT_A, true, offence(CASE_2_DEFENDANT_A_OFFENCE))));
        assertThat(result.removals()).isEqualTo(Map.of(Kind.DEFENDANT, 1));
    }

    @Test
    void check_defendantSentByItsMasterDefendantId_should_beRemoved() {
        final Result result = check(content(List.of(case2(),
                kase(CASE_1, defendant(CASE_1_DEFENDANT, true, offence(CASE_1_OFFENCE)),
                        defendant(MASTER_DEFENDANT_1, true, offence(CASE_1_OFFENCE)))), List.of()));

        assertThat(result.content().cases()).containsExactly(case2(), case1());
        assertThat(result.removals()).isEqualTo(Map.of(Kind.DEFENDANT, 1));
    }

    @Test
    void check_unselectedDefendantBesideASelectedOne_should_beKeptAsSent() {
        final ContentCase tree = kase(CASE_2, defendant(CASE_2_DEFENDANT_A, true, offence(CASE_2_DEFENDANT_A_OFFENCE)),
                defendant(CASE_2_DEFENDANT_B, false));

        assertThat(check(content(List.of(tree), List.of())).content().cases()).containsExactly(tree);
    }

    @Test
    void check_offenceNoLongerUnderItsDefendant_should_beRemovedAndTheRestKeptInOrder() {
        final Result result = check(content(List.of(kase(CASE_2,
                defendant(CASE_2_DEFENDANT_A, true, offence(CASE_2_DEFENDANT_A_OFFENCE), offence(UNKNOWN),
                        offence(CASE_2_DEFENDANT_B_OFFENCE)))), List.of()));

        assertThat(result.content().cases().getFirst().defendants().getFirst().offences())
                .containsExactly(offence(CASE_2_DEFENDANT_A_OFFENCE));
        assertThat(result.removals()).isEqualTo(Map.of(Kind.OFFENCE, 2));
    }

    @Test
    void check_selectedDefendantLeftWithoutOffences_should_beUnselected() {
        final Result result = check(content(List.of(kase(CASE_2,
                defendant(CASE_2_DEFENDANT_A, true, offence(CASE_2_DEFENDANT_A_OFFENCE)),
                defendant(CASE_2_DEFENDANT_B, true, offence(UNKNOWN)))), List.of()));

        assertThat(result.content().cases()).containsExactly(kase(CASE_2,
                defendant(CASE_2_DEFENDANT_A, true, offence(CASE_2_DEFENDANT_A_OFFENCE)),
                defendant(CASE_2_DEFENDANT_B, false)));
        assertThat(result.removals()).isEqualTo(Map.of(Kind.OFFENCE, 1, Kind.DEFENDANT_UNSELECTED, 1));
    }

    @Test
    void check_caseLeftWithoutSelectedDefendant_should_beRemoved() {
        final Result result = check(content(List.of(
                kase(CASE_1, defendant(CASE_1_DEFENDANT, true, offence(UNKNOWN))),
                kase(CASE_2, defendant(CASE_2_DEFENDANT_A, false)),
                case3()), List.of()));

        assertThat(result.content().cases()).containsExactly(case3());
        assertThat(result.removals())
                .isEqualTo(Map.of(Kind.OFFENCE, 1, Kind.DEFENDANT_UNSELECTED, 1, Kind.CASE, 2));
    }

    @Test
    void check_applicationNotInHearing_should_beRemoved() {
        final Result result = check(content(List.of(case1(), case3()), List.of(
                new ContentApplication(UNKNOWN, "SYNTH-TITLE", MASTER_DEFENDANT_1, List.of(CASE_1), "SYNTH-TEXT",
                        List.of()))));

        assertThat(result.content().applications()).isEmpty();
        assertThat(result.removals()).isEqualTo(Map.of(Kind.APPLICATION, 1));
    }

    @Test
    void check_applicationSubjectNotTheHearings_should_beRemoved() {
        final Result result = check(content(List.of(case1(), case2(), case3()), List.of(
                new ContentApplication(BREACH_APPLICATION, "SYNTH-TITLE", CASE_2_DEFENDANT_A, List.of(CASE_1, CASE_3),
                        "SYNTH-TEXT", List.of()))));

        assertThat(result.content().applications()).isEmpty();
    }

    @Test
    void check_applicationSubjectNotSelected_should_beRemovedWithItsOffences() {
        final Result result = check(content(List.of(case2()), List.of(breach(offence(CASE_3_OFFENCE)), other())));

        assertThat(result.content().applications()).containsExactly(other());
        assertThat(result.removals()).isEqualTo(Map.of(Kind.APPLICATION, 1));
    }

    @Test
    void check_applicationLinkedToACaseNotInTheTree_should_beRemoved() {
        final Result result = check(content(List.of(case1(), case2()), List.of(breach(), other())));

        assertThat(result.content().applications()).containsExactly(other());
    }

    @Test
    void check_applicationLinkedToACaseTheHearingDoesNotLink_should_beRemoved() {
        final Result result = check(content(List.of(case1(), case2()), List.of(
                new ContentApplication(OTHER_APPLICATION, "SYNTH-TITLE", CASE_2_DEFENDANT_B, List.of(CASE_2, CASE_1),
                        "SYNTH-TEXT", List.of()))));

        assertThat(result.content().applications()).isEmpty();
    }

    @Test
    void check_clonedOffenceNotInHearing_should_beRemovedAndTheApplicationKept() {
        final Result result = check(content(List.of(case1(), case3()),
                List.of(breach(offence(UNKNOWN), offence(CASE_3_OFFENCE)))));

        assertThat(result.content().applications()).containsExactly(breach(offence(CASE_3_OFFENCE)));
        assertThat(result.removals()).isEqualTo(Map.of(Kind.CLONED_OFFENCE, 1));
    }

    @Test
    void check_applicationLeftWithoutClonedOffences_should_beKept() {
        final Result result = check(content(List.of(case1(), case3()), List.of(breach(offence(UNKNOWN)))));

        assertThat(result.content().applications()).containsExactly(breach());
        assertThat(result.removals()).isEqualTo(Map.of(Kind.CLONED_OFFENCE, 1));
    }

    @Test
    void check_sameOffenceUnderDefendantAndApplication_should_beKeptInBoth() {
        final Result result = check(content(List.of(case1(), case3()), List.of(breach(offence(CASE_3_OFFENCE)))));

        assertThat(result.content().cases()).containsExactly(case1(), case3());
        assertThat(result.content().applications()).containsExactly(breach(offence(CASE_3_OFFENCE)));
    }

    @Test
    void check_removals_should_keepTheOrderOfWhatIsLeft() {
        final Result result = check(content(
                List.of(case3(), kase(UNKNOWN, defendant(UNKNOWN, true, offence(UNKNOWN))), case2(), case1()),
                List.of(other(), breach())));

        assertThat(result.content().cases()).containsExactly(case3(), case2(), case1());
        assertThat(result.content().applications()).containsExactly(other(), breach());
    }

    @Test
    void check_everythingRemovedOrEmptyTree_should_returnAnEmptyTree() {
        final Result removed = check(content(List.of(kase(UNKNOWN, defendant(UNKNOWN, true))), List.of()));
        final Result empty = check(new SubmissionContent(1, "10:30", null, null));

        assertThat(removed.content()).isEqualTo(content(List.of(), List.of()));
        assertThat(empty.content()).isEqualTo(new SubmissionContent(1, "10:30", List.of(), List.of()));
    }

    @Test
    void check_removal_should_logIdsOnlyAndCountByKindAndOperation() {
        check(content(List.of(kase(CASE_2,
                defendant(CASE_2_DEFENDANT_A, true, offence(CASE_2_DEFENDANT_A_OFFENCE), offence(UNKNOWN)))),
                List.of()));

        final List<String> messages = logs.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
        assertThat(messages).anySatisfy(message -> assertThat(message)
                .contains("kind=OFFENCE", "itemId=" + UNKNOWN, "reason=not_in_hearing", "hearingId=" + HEARING,
                        "hearingDay=" + DAY, "operation=SAVE"));
        assertThat(messages).noneMatch(message -> message.contains("SYNTH-"));
        assertThat(meterRegistry.counter(HearingCheckService.REMOVALS_COUNTER, "kind", "OFFENCE", "operation", "SAVE")
                .count()).isEqualTo(1.0);
    }

    private Result check(final SubmissionContent tree) {
        return service.check(SNAPSHOT, DAY, tree, Operation.SAVE);
    }

    private static Logger logger() {
        return (Logger) LoggerFactory.getLogger(HearingCheckService.class);
    }

    private static SubmissionContent content(final List<ContentCase> cases, final List<ContentApplication> apps) {
        return new SubmissionContent(1, null, cases, apps);
    }

    private static ContentCase case1() {
        return kase(CASE_1, defendant(CASE_1_DEFENDANT, true, offence(CASE_1_OFFENCE)));
    }

    private static ContentCase case2() {
        return kase(CASE_2, defendant(CASE_2_DEFENDANT_A, true, offence(CASE_2_DEFENDANT_A_OFFENCE)),
                defendant(CASE_2_DEFENDANT_B, true, offence(CASE_2_DEFENDANT_B_OFFENCE)));
    }

    private static ContentCase case3() {
        return kase(CASE_3, defendant(CASE_3_DEFENDANT, true, offence(CASE_3_OFFENCE)));
    }

    private static ContentApplication breach(final ContentOffence... offences) {
        return new ContentApplication(BREACH_APPLICATION, "SYNTH-TITLE", MASTER_DEFENDANT_1, List.of(CASE_1, CASE_3),
                "SYNTH-TEXT", Arrays.asList(offences));
    }

    private static ContentApplication other() {
        return new ContentApplication(OTHER_APPLICATION, "SYNTH-TITLE", CASE_2_DEFENDANT_B, List.of(CASE_2),
                "SYNTH-TEXT", List.of());
    }

    private static ContentCase kase(final UUID caseId, final ContentDefendant... defendants) {
        return new ContentCase(caseId, Arrays.asList(defendants));
    }

    private static ContentDefendant defendant(final UUID defendantId, final boolean selected,
                                              final ContentOffence... offences) {
        return new ContentDefendant(defendantId, selected, Arrays.asList(offences));
    }

    private static ContentOffence offence(final UUID offenceId) {
        return new ContentOffence(offenceId, "1", "SYNTH-TITLE", "SYNTH-WORDING", "SYNTH-TEXT");
    }
}
