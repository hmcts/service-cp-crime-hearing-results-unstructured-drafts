package uk.gov.hmcts.cp.unstructureddrafts.integration;

import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.exactly;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.BREACH_APPLICATION;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_1;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_1_DEFENDANT;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_1_OFFENCE;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_3;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_3_DEFENDANT;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_3_OFFENCE;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.COURT_CENTRE;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.COURT_ROOM;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.DAY;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.HEARING;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.MASTER_DEFENDANT_1;

import com.github.tomakehurst.wiremock.WireMockServer;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingSnapshot;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingSnapshot.DayLocation;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.ContentApplication;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.ContentCase;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.ContentDefendant;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.ContentOffence;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.SubmissionContent;
import uk.gov.hmcts.cp.unstructureddrafts.services.HearingCheckService;
import uk.gov.hmcts.cp.unstructureddrafts.services.HearingCheckService.Kind;
import uk.gov.hmcts.cp.unstructureddrafts.services.HearingCheckService.Operation;
import uk.gov.hmcts.cp.unstructureddrafts.services.HearingCheckService.Result;
import uk.gov.hmcts.cp.unstructureddrafts.support.PostgresTestConfiguration;

/**
 * The hearing check as the application wires it ({@code application-clients.yml},
 * {@code ClientsConfig}, the pooled HTTP stack), against the WireMock hearing stub in
 * {@code docker/wiremock}, whose body is the SIT sample answer with synthetic values.
 */
@SpringBootTest
@Import(PostgresTestConfiguration.class)
class HearingCheckIT {

    private static final String USER = "11111111-1111-4111-8111-111111111111";
    private static final String HEARING_URL = "/hearing-query-api/query/api/rest/hearing/hearings/" + HEARING;
    private static final UUID NOT_IN_HEARING = UUID.fromString("0e000000-0000-4000-8000-0000000000ff");

    static final WireMockServer WIREMOCK = new WireMockServer(options().dynamicPort()
            .usingFilesUnderDirectory("docker/wiremock"));

    @Autowired
    private HearingCheckService hearingCheckService;

    @BeforeAll
    static void startWireMock() {
        WIREMOCK.start();
    }

    @AfterAll
    static void stopWireMock() {
        WIREMOCK.stop();
    }

    @DynamicPropertySource
    static void gateway(final DynamicPropertyRegistry registry) {
        registry.add("cqrs.client.base-url", WIREMOCK::baseUrl);
    }

    @BeforeEach
    void resetRequests() {
        WIREMOCK.resetRequests();
    }

    @Test
    void check_draftAgainstTheSampleHearing_should_keepWhatTheHearingHoldsAndRemoveTheRest() {
        final ContentOffence notInHearing = offence(NOT_IN_HEARING);
        final SubmissionContent draft = new SubmissionContent(1, "10:30", List.of(
                kase(CASE_1, defendant(CASE_1_DEFENDANT, offence(CASE_1_OFFENCE), notInHearing)),
                kase(NOT_IN_HEARING, defendant(NOT_IN_HEARING, offence(NOT_IN_HEARING))),
                kase(CASE_3, defendant(CASE_3_DEFENDANT, offence(CASE_3_OFFENCE)))),
                List.of(new ContentApplication(BREACH_APPLICATION, "SYNTH-TITLE", MASTER_DEFENDANT_1,
                        List.of(CASE_1, CASE_3), "SYNTH-TEXT", List.of(offence(CASE_3_OFFENCE)))));

        final HearingSnapshot hearing = hearingCheckService.hearing(HEARING, USER).orElseThrow();
        final Result result = hearingCheckService.check(hearing, DAY, draft, Operation.SAVE);

        assertThat(result.content()).isEqualTo(new SubmissionContent(1, "10:30", List.of(
                kase(CASE_1, defendant(CASE_1_DEFENDANT, offence(CASE_1_OFFENCE))),
                kase(CASE_3, defendant(CASE_3_DEFENDANT, offence(CASE_3_OFFENCE)))),
                draft.applications()));
        assertThat(result.removals()).isEqualTo(Map.of(Kind.OFFENCE, 1, Kind.CASE, 1));
        assertThat(hearing.magistrates()).isTrue();
        assertThat(hearing.sittingDays()).containsEntry(DAY, new DayLocation(COURT_CENTRE, COURT_ROOM));
        WIREMOCK.verify(exactly(1), getRequestedFor(urlPathEqualTo(HEARING_URL))
                .withHeader("CJSCPPUID", equalTo(USER))
                .withHeader("Accept", equalTo("application/vnd.hearing.get.hearing+json")));
    }

    private static ContentCase kase(final UUID caseId, final ContentDefendant defendant) {
        return new ContentCase(caseId, List.of(defendant));
    }

    private static ContentDefendant defendant(final UUID defendantId, final ContentOffence... offences) {
        return new ContentDefendant(defendantId, true, List.of(offences));
    }

    private static ContentOffence offence(final UUID offenceId) {
        return new ContentOffence(offenceId, "1", "SYNTH-TITLE", "SYNTH-WORDING", "SYNTH-TEXT");
    }
}
