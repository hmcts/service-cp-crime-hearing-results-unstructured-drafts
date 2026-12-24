package uk.gov.hmcts.cp.unstructureddrafts.integration;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.exactly;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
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
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.DAY;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.HEARING;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.MASTER_DEFENDANT_1;
import static uk.gov.hmcts.cp.unstructureddrafts.support.ProblemAssertions.assertProblem;

import com.github.tomakehurst.wiremock.WireMockServer;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.cp.unstructureddrafts.support.PostgresTestConfiguration;
import uk.gov.hmcts.cp.unstructureddrafts.support.SubmissionRows;

/**
 * {@code getSubmission} end to end (CRA-499): the real filter chain, Postgres, and hearing answered by
 * the WireMock stub built from the SIT sample ({@code docker/wiremock}). Rows are seeded with SQL.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(PostgresTestConfiguration.class)
class GetSubmissionIT {

    private static final String PERMISSIONS =
            "/usersgroups-query-api/query/api/rest/usersgroups/users/logged-in-user/permissions";
    private static final String HEARING_URL = "/hearing-query-api/query/api/rest/hearing/hearings/";
    private static final String CPR_USER = "11111111-1111-4111-8111-111111111111";
    private static final UUID SAVER = UUID.fromString("9a2e0000-0000-4000-8000-000000000061");
    private static final UUID NOT_IN_HEARING = UUID.fromString("0e000000-0000-4000-8000-0000000000ff");
    private static final LocalDate NOT_SITTING = LocalDate.of(2026, 12, 1);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    static final WireMockServer WIREMOCK = new WireMockServer(options().dynamicPort()
            .usingFilesUnderDirectory("docker/wiremock"));

    @LocalServerPort
    private int port;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactionManager;

    private final HttpClient http = HttpClient.newHttpClient();
    private SubmissionRows rows;

    @BeforeAll
    static void startWireMock() {
        WIREMOCK.start();
    }

    @AfterAll
    static void stopWireMock() {
        WIREMOCK.stop();
    }

    @DynamicPropertySource
    static void dependencies(final DynamicPropertyRegistry registry) {
        registry.add("authz.http.identity-url-template", () -> WIREMOCK.baseUrl() + PERMISSIONS);
        registry.add("cqrs.client.base-url", WIREMOCK::baseUrl);
    }

    @BeforeEach
    void reset() {
        WIREMOCK.resetToDefaultMappings();
        rows = new SubmissionRows(jdbc, transactionManager);
        rows.truncate();
    }

    @Test
    void load_nothingSaved_should_answerNotStartedWithEtag0AndOneHearingCall() throws Exception {
        final HttpResponse<String> response = load(HEARING, DAY);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("ETag")).hasValue("\"0\"");
        final JsonNode body = JSON.readTree(response.body());
        assertThat(body.path("submissionStatus").asString()).isEqualTo("NOT_STARTED");
        assertThat(body.path("draft")).isEqualTo(JSON.readTree(
                "{\"draftVersion\":0,\"hasUnsubmittedChanges\":false,\"cases\":[],\"applications\":[]}"));
        assertThat(body.has("submissionId")).isFalse();
        assertThat(body.has("latestVersion")).isFalse();
        assertRules(body, true, false, false);
        WIREMOCK.verify(exactly(1), getRequestedFor(urlPathEqualTo(HEARING_URL + HEARING)));
    }

    @Test
    void load_draftWithItemsTheHearingNoLongerHolds_should_leaveThemOutAddNamesAndWriteNothing()
            throws Exception {
        final String content =
                """
                {"schemaVersion":1,"announcedTime":"10:3O","cases":[
                  {"caseId":"%s","defendants":[{"defendantId":"%s","selected":true,"offences":[
                    {"offenceId":"%s","number":"1","title":"SYNTH-TITLE","wording":"SYNTH-WORDING","text":"SYNTH-TEXT"},
                    {"offenceId":"%s","text":"SYNTH-GONE"}]}]},
                  {"caseId":"%s","defendants":[{"defendantId":"%s","selected":true,"offences":[{"offenceId":"%s"}]}]},
                  {"caseId":"%s","defendants":[{"defendantId":"%s","selected":true,"offences":[{"offenceId":"%s"}]}]}],
                 "applications":[{"applicationId":"%s","title":"SYNTH-APP","subjectDefendantId":"%s",
                   "linkedCaseIds":["%s","%s"],"text":"SYNTH-APP-TEXT","offences":[{"offenceId":"%s"}]}]}
                """.formatted(CASE_1, CASE_1_DEFENDANT, CASE_1_OFFENCE, NOT_IN_HEARING, NOT_IN_HEARING,
                NOT_IN_HEARING, NOT_IN_HEARING, CASE_3, CASE_3_DEFENDANT, CASE_3_OFFENCE, BREACH_APPLICATION,
                MASTER_DEFENDANT_1, CASE_1, CASE_3, CASE_3_OFFENCE);
        final UUID rowId = rows.insertDraftWithContent(HEARING, DAY, content);
        final Map<String, Object> before = rows.row(rowId);

        final HttpResponse<String> response = load(HEARING, DAY);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("ETag")).hasValue("\"1\"");
        final JsonNode body = JSON.readTree(response.body());
        assertThat(body.path("submissionStatus").asString()).isEqualTo("DRAFT");
        assertThat(body.path("submissionId").asString()).isEqualTo(before.get("submission_id").toString());
        final JsonNode draft = body.path("draft");
        assertThat(draft.path("draftVersion").asInt()).isEqualTo(1);
        assertThat(draft.path("hasUnsubmittedChanges").asBoolean()).isTrue();
        assertThat(draft.path("announcedTime").asString()).isEqualTo("10:3O");
        assertThat(draft.has("basedOnVersion")).isFalse();
        assertThat(draft.path("cases")).hasSize(2);
        final JsonNode case1 = draft.path("cases").get(0);
        assertThat(case1.path("caseId").asString()).isEqualTo(CASE_1.toString());
        assertThat(case1.path("caseUrn").asString()).isEqualTo("SYNTHURN0001");
        assertThat(case1.path("defendants").get(0).path("name").asString()).isEqualTo("SampleFirst1 SAMPLELAST1");
        assertThat(case1.path("defendants").get(0).path("offences")).hasSize(1);
        assertThat(case1.path("defendants").get(0).path("offences").get(0).path("text").asString())
                .isEqualTo("SYNTH-TEXT");
        assertThat(draft.path("cases").get(1).path("caseId").asString()).isEqualTo(CASE_3.toString());
        assertThat(draft.path("applications").get(0).path("offences").get(0).path("offenceId").asString())
                .isEqualTo(CASE_3_OFFENCE.toString());
        assertRules(body, true, false, true);
        assertThat(rows.row(rowId)).isEqualTo(before);
    }

    @Test
    void load_submittedVersionWithFailedEmail_should_answerSubmittedWithLatestVersion() throws Exception {
        final UUID submissionId = UUID.randomUUID();
        rows.insertSubmitted(HEARING, DAY, submissionId, 2, 6, SAVER, Instant.parse("2026-12-01T11:18:52Z"));
        rows.insertEmail(submissionId, 2, UUID.randomUUID(), "FAILED_TO_SEND");

        final HttpResponse<String> response = load(HEARING, DAY);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("ETag")).hasValue("\"6\"");
        final JsonNode body = JSON.readTree(response.body());
        assertThat(body.path("submissionStatus").asString()).isEqualTo("SUBMITTED");
        assertThat(body.path("draft").path("basedOnVersion").asInt()).isEqualTo(2);
        assertThat(body.path("draft").path("hasUnsubmittedChanges").asBoolean()).isFalse();
        final JsonNode latest = body.path("latestVersion");
        assertThat(latest.path("version").asInt()).isEqualTo(2);
        assertThat(latest.path("priority").asString()).isEqualTo("URGENT");
        assertThat(latest.path("notificationStatus").asString()).isEqualTo("FAILED_TO_SEND");
        assertThat(latest.path("failedAt").asString()).isEqualTo("2026-12-01T11:01:00Z");
        assertThat(latest.has("sentAt")).isFalse();
        assertRules(body, false, true, false);
    }

    @Test
    void load_draftOnlyForAnotherDayOrHearing_should_answerNotStarted() throws Exception {
        rows.insertDraftWithContent(HEARING, NOT_SITTING, SubmissionRows.EMPTY_CONTENT);
        rows.insertDraftWithContent(UUID.fromString("7f1c2a4e-0000-4000-8000-0000000000aa"), DAY,
                SubmissionRows.EMPTY_CONTENT);

        final HttpResponse<String> response = load(HEARING, DAY);

        assertThat(response.headers().firstValue("ETag")).hasValue("\"0\"");
        assertThat(JSON.readTree(response.body()).path("submissionStatus").asString()).isEqualTo("NOT_STARTED");
    }

    @Test
    void load_draftBasedOnVersionWhoseEmailFailed_should_showBasedOnAndFailedLatestVersion() throws Exception {
        final UUID submissionId = UUID.randomUUID();
        final UUID version2 = rows.insertSubmitted(HEARING, DAY, submissionId, 2, 6, SAVER,
                Instant.parse("2026-12-01T11:18:52Z"));
        rows.insertEmail(submissionId, 2, UUID.randomUUID(), "FAILED_TO_SEND");
        rows.insertDraft(HEARING, DAY, submissionId, version2, 7, SAVER, Instant.parse("2026-12-01T12:00:00Z"));

        final HttpResponse<String> response = load(HEARING, DAY);

        assertThat(response.headers().firstValue("ETag")).hasValue("\"7\"");
        final JsonNode body = JSON.readTree(response.body());
        assertThat(body.path("submissionStatus").asString()).isEqualTo("DRAFT");
        assertThat(body.path("draft").path("basedOnVersion").asInt()).isEqualTo(2);
        assertThat(body.path("draft").path("updatedAt").asString()).isEqualTo("2026-12-01T12:00:00Z");
        assertThat(body.path("latestVersion").path("notificationStatus").asString()).isEqualTo("FAILED_TO_SEND");
        assertThat(body.path("latestVersion").has("sentAt")).isFalse();
    }

    @Test
    void load_dayTheHearingDoesNotSit_should_answer200ReadOnly() throws Exception {
        rows.insertDraftWithContent(HEARING, NOT_SITTING, SubmissionRows.EMPTY_CONTENT);

        final HttpResponse<String> response = load(HEARING, NOT_SITTING);

        assertThat(response.statusCode()).isEqualTo(200);
        assertRules(JSON.readTree(response.body()), false, false, false);
    }

    @Test
    void load_hearingNotFound_should_answer502WithoutTheStoredTree() throws Exception {
        final UUID unknown = UUID.fromString("7f1c2a4e-0000-4000-8000-0000000000ff");
        rows.insertDraftWithContent(unknown, DAY, SubmissionRows.EMPTY_CONTENT);

        assertProblem(load(unknown, DAY), 502, "DEPENDENCY_FAILED");
    }

    @Test
    void load_hearingRefusesTheUser_should_answer403() throws Exception {
        WIREMOCK.stubFor(get(urlPathEqualTo(HEARING_URL + HEARING)).atPriority(0)
                .willReturn(aResponse().withStatus(403).withBody("SYNTH-HEARING-BODY")));

        final JsonNode problem = assertProblem(load(HEARING, DAY), 403, "DEPENDENCY_ACCESS_DENIED");

        assertThat(problem.toString()).doesNotContain("SYNTH-HEARING-BODY");
    }

    @Test
    void load_hearingFails_should_answer502() throws Exception {
        WIREMOCK.stubFor(get(urlPathEqualTo(HEARING_URL + HEARING)).atPriority(0)
                .willReturn(aResponse().withStatus(500)));

        assertProblem(load(HEARING, DAY), 502, "DEPENDENCY_FAILED");
    }

    private HttpResponse<String> load(final UUID hearingId, final LocalDate day) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port
                        + "/unstructured-drafts/hearings/" + hearingId + "/" + day + "/submission"))
                .header("CJSCPPUID", CPR_USER)
                .GET()
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private static void assertRules(final JsonNode body, final boolean canEdit, final boolean canUpdate,
                                    final boolean canSubmit) {
        final JsonNode rules = body.path("rules");
        assertThat(rules.path("canEdit").asBoolean()).as("canEdit").isEqualTo(canEdit);
        assertThat(rules.path("canUpdate").asBoolean()).as("canUpdate").isEqualTo(canUpdate);
        assertThat(rules.path("canSubmit").asBoolean()).as("canSubmit").isEqualTo(canSubmit);
    }
}
