package uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.mapper;

import static org.assertj.core.api.Assertions.assertThat;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.BREACH_APPLICATION;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_1;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_1_DEFENDANT;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_1_OFFENCE;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_2;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_2_DEFENDANT_A;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_2_DEFENDANT_B;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_3;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_3_DEFENDANT;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_3_OFFENCE;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.COURT_CENTRE;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.COURT_ROOM;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.DAY;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.HEARING;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.MASTER_DEFENDANT_1;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.OTHER_APPLICATION;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingResponse.CourtApplication;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingResponse.CourtApplicationCase;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingResponse.CourtCentre;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingResponse.CourtOrder;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingResponse.CourtOrderOffence;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingResponse.Defendant;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingResponse.Hearing;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingResponse.HearingDay;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingResponse.LegalEntityDefendant;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingResponse.Offence;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingResponse.Organisation;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingResponse.PersonDefendant;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingResponse.PersonDetails;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingResponse.ProsecutionCase;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingResponse.ProsecutionCaseIdentifier;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingResponse.Subject;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingSnapshot;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingSnapshot.ApplicationView;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingSnapshot.DayLocation;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingSnapshot.DefendantView;
import uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture;

class HearingDtoMapperTest {

    private static final UUID ID = UUID.fromString("7f1c2a4e-0000-4000-8000-0000000000f1");
    private static final UUID OTHER_CENTRE = UUID.fromString("7f1c2a4e-0000-4000-8000-0000000000f2");
    private static final UUID OTHER_ROOM = UUID.fromString("7f1c2a4e-0000-4000-8000-0000000000f3");

    private final HearingDtoMapper mapper = new HearingDtoMapper();

    @Test
    void map_sampleHearing_should_holdItsIdsAndDay() {
        final HearingSnapshot snapshot = mapper.toSnapshot(HearingFixture.response().hearing());

        assertThat(snapshot.hearingId()).isEqualTo(HEARING);
        assertThat(snapshot.magistrates()).isTrue();
        assertThat(snapshot.sittingDays()).containsExactly(
                Map.entry(DAY, new DayLocation(COURT_CENTRE, COURT_ROOM)));
        assertThat(snapshot.cases()).containsOnlyKeys(CASE_1, CASE_2, CASE_3);
        assertThat(snapshot.cases().get(CASE_1)).containsOnlyKeys(CASE_1_DEFENDANT);
        assertThat(snapshot.cases().get(CASE_1).get(CASE_1_DEFENDANT))
                .isEqualTo(new DefendantView(MASTER_DEFENDANT_1, "SampleFirst1 SAMPLELAST1", Set.of(CASE_1_OFFENCE)));
        assertThat(snapshot.cases().get(CASE_2)).containsOnlyKeys(CASE_2_DEFENDANT_A, CASE_2_DEFENDANT_B);
        assertThat(snapshot.cases().get(CASE_2).get(CASE_2_DEFENDANT_A).offenceIds()).hasSize(3);
        assertThat(snapshot.cases().get(CASE_3).get(CASE_3_DEFENDANT).offenceIds()).containsExactly(CASE_3_OFFENCE);
        assertThat(snapshot.caseUrns()).containsExactly(Map.entry(CASE_1, "SYNTHURN0001"),
                Map.entry(CASE_2, "SYNTHURN0003"), Map.entry(CASE_3, "SYNTHURN0002"));
    }

    @Test
    void map_casesAndDefendants_should_deriveUrnAndDisplayName() {
        final Hearing hearing = new Hearing(ID, "MAGISTRATES", null, null, List.of(
                new ProsecutionCase(CASE_1, new ProsecutionCaseIdentifier(null, "SYNTH-SPI-REF"), List.of(
                        new Defendant(CASE_1_DEFENDANT, null, null,
                                new LegalEntityDefendant(new Organisation("SYNTH Org Ltd")), null))),
                new ProsecutionCase(CASE_2, new ProsecutionCaseIdentifier("SYNTHURN", "SYNTH-SPI-REF"), List.of(
                        new Defendant(CASE_2_DEFENDANT_A, null,
                                new PersonDefendant(new PersonDetails("Sam", "Sample")), null, null),
                        new Defendant(CASE_2_DEFENDANT_B, null,
                                new PersonDefendant(new PersonDetails(null, "Ilık")), null, null))),
                new ProsecutionCase(CASE_3, new ProsecutionCaseIdentifier(null, null), List.of(
                        new Defendant(CASE_3_DEFENDANT, null, new PersonDefendant(new PersonDetails(null, null)),
                                new LegalEntityDefendant(null), null),
                        new Defendant(MASTER_DEFENDANT_1, null, new PersonDefendant(null), null, null))),
                new ProsecutionCase(null, new ProsecutionCaseIdentifier("SYNTHURN-NO-ID", null), null)),
                null);

        final HearingSnapshot snapshot = mapper.toSnapshot(hearing);

        assertThat(snapshot.caseUrns()).containsExactly(Map.entry(CASE_1, "SYNTH-SPI-REF"), Map.entry(CASE_2, "SYNTHURN"));
        assertThat(snapshot.cases().get(CASE_1).get(CASE_1_DEFENDANT).displayName()).isEqualTo("SYNTH Org Ltd");
        assertThat(snapshot.cases().get(CASE_2).get(CASE_2_DEFENDANT_A).displayName()).isEqualTo("Sam SAMPLE");
        assertThat(snapshot.cases().get(CASE_2).get(CASE_2_DEFENDANT_B).displayName()).isEqualTo("ILIK");
        assertThat(snapshot.cases().get(CASE_3).get(CASE_3_DEFENDANT).displayName()).isNull();
        assertThat(snapshot.cases().get(CASE_3).get(MASTER_DEFENDANT_1).displayName()).isNull();
    }

    @Test
    void print_nameHoldingRecords_should_printNoNamesOrUrns() {
        final HearingSnapshot snapshot = mapper.toSnapshot(HearingFixture.response().hearing());

        assertThat(snapshot.toString() + snapshot.cases().get(CASE_1).get(CASE_1_DEFENDANT)
                + HearingFixture.response().hearing().prosecutionCases())
                .contains(CASE_1.toString())
                .doesNotContain("SampleFirst", "SampleLast", "SAMPLELAST", "SYNTHURN");
        assertThat(new Organisation("SYNTH Org Ltd").toString()).doesNotContain("SYNTH");
    }

    @Test
    void map_breachApplication_should_takeLinkedCasesAndClonedOffencesFromTheOrder() {
        final HearingSnapshot snapshot = mapper.toSnapshot(HearingFixture.response().hearing());

        assertThat(snapshot.applications()).containsOnlyKeys(BREACH_APPLICATION, OTHER_APPLICATION);
        final ApplicationView breach = snapshot.applications().get(BREACH_APPLICATION);
        assertThat(breach.subjectMasterDefendantId()).isEqualTo(MASTER_DEFENDANT_1);
        assertThat(breach.linkedCaseIds()).containsExactly(CASE_1, CASE_3);
        assertThat(breach.clonedOffenceIds()).containsExactly(CASE_3_OFFENCE);
        final ApplicationView other = snapshot.applications().get(OTHER_APPLICATION);
        assertThat(other.subjectMasterDefendantId()).isEqualTo(CASE_2_DEFENDANT_B);
        assertThat(other.linkedCaseIds()).containsExactly(CASE_2);
        assertThat(other.clonedOffenceIds()).isEmpty();
    }

    @Test
    void map_otherJurisdictionOrNone_should_notBeMagistrates() {
        assertThat(mapper.toSnapshot(hearing("CROWN", null, List.of())).magistrates()).isFalse();
        assertThat(mapper.toSnapshot(hearing(null, null, List.of())).magistrates()).isFalse();
    }

    @Test
    void map_sittingAfterMidnightInSummerTime_should_beTheLondonDate() {
        final HearingSnapshot snapshot = mapper.toSnapshot(hearing("MAGISTRATES", null, List.of(
                new HearingDay(Instant.parse("2026-06-30T23:30:00Z"), false, OTHER_CENTRE, OTHER_ROOM))));

        assertThat(snapshot.sittingDays()).containsOnlyKeys(LocalDate.of(2026, 7, 1));
    }

    @Test
    void map_cancelledOrUndatedDay_should_notSit() {
        final HearingSnapshot snapshot = mapper.toSnapshot(hearing("MAGISTRATES", null, List.of(
                new HearingDay(Instant.parse("2026-12-01T10:00:00Z"), true, OTHER_CENTRE, OTHER_ROOM),
                new HearingDay(null, false, OTHER_CENTRE, OTHER_ROOM),
                new HearingDay(Instant.parse("2026-12-05T10:00:00Z"), null, OTHER_CENTRE, OTHER_ROOM))));

        assertThat(snapshot.sittingDays()).containsOnlyKeys(LocalDate.of(2026, 12, 5));
    }

    @Test
    void map_dayWithoutCentreOrRoom_should_fallBackToTheHearings() {
        final HearingSnapshot withFallback = mapper.toSnapshot(hearing("MAGISTRATES",
                new CourtCentre(COURT_CENTRE, COURT_ROOM),
                List.of(new HearingDay(Instant.parse("2026-12-01T10:00:00Z"), false, null, null))));
        final HearingSnapshot withNothing = mapper.toSnapshot(hearing("MAGISTRATES", null,
                List.of(new HearingDay(Instant.parse("2026-12-01T10:00:00Z"), false, null, null))));

        assertThat(withFallback.sittingDays().get(LocalDate.of(2026, 12, 1)))
                .isEqualTo(new DayLocation(COURT_CENTRE, COURT_ROOM));
        assertThat(withNothing.sittingDays().get(LocalDate.of(2026, 12, 1))).isEqualTo(new DayLocation(null, null));
    }

    @Test
    void map_missingListsAndIds_should_readAsEmptyAndSkipEntries() {
        final Hearing hearing = new Hearing(ID, "MAGISTRATES", null, null, List.of(
                new ProsecutionCase(null, null, null),
                new ProsecutionCase(CASE_1, null, List.of(new Defendant(null, null, null, null, null),
                        new Defendant(CASE_1_DEFENDANT, MASTER_DEFENDANT_1, null, null,
                                List.of(new Offence(null)))))),
                List.of(new CourtApplication(null, null, null, null),
                        new CourtApplication(BREACH_APPLICATION, new Subject(null), null,
                                new CourtOrder(List.of(new CourtOrderOffence(CASE_3, null)))),
                        new CourtApplication(OTHER_APPLICATION, null,
                                List.of(new CourtApplicationCase(null, null)), new CourtOrder(null))));

        final HearingSnapshot snapshot = mapper.toSnapshot(hearing);

        assertThat(snapshot.sittingDays()).isEmpty();
        assertThat(snapshot.cases()).containsOnlyKeys(CASE_1);
        assertThat(snapshot.cases().get(CASE_1).get(CASE_1_DEFENDANT).offenceIds()).isEmpty();
        assertThat(snapshot.applications().get(BREACH_APPLICATION))
                .isEqualTo(new ApplicationView(null, Set.of(CASE_3), Set.of()));
        assertThat(snapshot.applications().get(OTHER_APPLICATION))
                .isEqualTo(new ApplicationView(null, Set.of(), Set.of()));
    }

    private static Hearing hearing(final String jurisdictionType, final CourtCentre centre,
                                   final List<HearingDay> days) {
        return new Hearing(ID, jurisdictionType, centre, days, List.of(), List.of());
    }
}
