package uk.gov.hmcts.cp.unstructureddrafts.integration;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.BREACH_APPLICATION;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_1;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_1_DEFENDANT;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_1_OFFENCE;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_3;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_3_OFFENCE;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.COURT_CENTRE;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.COURT_ROOM;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.DAY;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.HEARING;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.MASTER_DEFENDANT_1;
import static uk.gov.hmcts.cp.unstructureddrafts.support.ProblemAssertions.assertProblem;

import com.github.tomakehurst.wiremock.WireMockServer;
import io.micrometer.core.instrument.MeterRegistry;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Time;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.cp.unstructureddrafts.services.SubmissionService;
import uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture;
import uk.gov.hmcts.cp.unstructureddrafts.support.PostgresTestConfiguration;
import uk.gov.hmcts.cp.unstructureddrafts.support.SubmissionRows;

/**
 * {@code saveDraft} end to end (CRA-501, and the dormant first save after a submit, CRA-502): the
 * real filter chain, Postgres, and hearing answered by the WireMock stub ({@code docker/wiremock}).
 * Submitted versions are seeded with SQL, as the API cannot create them yet.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(PostgresTestConfiguration.class)
class SaveDraftIT {

    private static final String PERMISSIONS =
            "/usersgroups-query-api/query/api/rest/usersgroups/users/logged-in-user/permissions";
    private static final String HEARING_URL = "/hearing-query-api/query/api/rest/hearing/hearings/";
    private static final String CPR_USER = "11111111-1111-4111-8111-111111111111";
    private static final UUID SAVER = UUID.fromString("9a2e0000-0000-4000-8000-000000000071");
    private static final Instant SAVED_AT = Instant.parse("2026-12-01T09:00:00Z");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    static final WireMockServer WIREMOCK = new WireMockServer(options().dynamicPort()
            .usingFilesUnderDirectory("docker/wiremock"));

    @LocalServerPort
    private int port;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private MeterRegistry meterRegistry;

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
    void save_firstSave_should_insertVersion1WithTheDaysCourtRoomAndAnswerEtag1() throws Exception {
        final HttpResponse<String> response = save(HEARING, "\"0\"", draft("TESTING", "10:45", "SYNTH-TEXT",
                ",\"unknownProperty\":true"));

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("ETag")).hasValue("\"1\"");
        final JsonNode body = JSON.readTree(response.body());
        assertThat(body.path("submissionStatus").asString()).isEqualTo("DRAFT");
        assertThat(body.path("draft").path("draftVersion").asInt()).isEqualTo(1);
        assertThat(body.path("draft").path("updatedBy").asString()).isEqualTo(CPR_USER);
        assertThat(body.path("draft").path("cases").path(0).path("caseUrn").asString()).isNotBlank();
        final Map<String, Object> row = jdbc.queryForMap("SELECT * FROM submission");
        assertThat(row).containsEntry("status", "DRAFT").containsEntry("row_version", 1)
                .containsEntry("court_centre_id", COURT_CENTRE).containsEntry("court_room_id", COURT_ROOM)
                .containsEntry("announced_time", Time.valueOf(LocalTime.of(10, 45)))
                .containsEntry("reason_for_use", "TESTING").containsEntry("reason_for_use_text", null);
        assertThat(row.get("submission_id").toString()).isEqualTo(body.path("submissionId").asString());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM submission_email", Integer.class)).isZero();
    }

    @Test
    void save_laterSave_should_replaceTheTreeAndAnswerTheNextEtag() throws Exception {
        final UUID submissionId = UUID.randomUUID();
        final UUID id = rows.insertDraft(HEARING, DAY, submissionId, null, 1, SAVER, SAVED_AT);

        final HttpResponse<String> response = save(HEARING, "\"1\"", draft("TESTING", "25:99", "SYNTH-NEW", ""));

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("ETag")).hasValue("\"2\"");
        final Map<String, Object> row = rows.row(id);
        assertThat(row).containsEntry("row_version", 2).containsEntry("submission_id", submissionId)
                .containsEntry("announced_time", null).containsEntry("updated_by", UUID.fromString(CPR_USER));
        assertThat(rows.content(id)).contains("SYNTH-NEW").contains("25:99");
    }

    @Test
    void save_staleIfMatch_should_answer409WithTheSaverAndLeaveTheRow() throws Exception {
        final UUID id = rows.insertDraft(HEARING, DAY, UUID.randomUUID(), null, 4, SAVER, SAVED_AT);
        final Map<String, Object> before = rows.row(id);

        final JsonNode problem = assertProblem(save(HEARING, "\"3\"", draft("TESTING", null, "SYNTH-TEXT", "")),
                409, "DRAFT_CHANGED");

        assertThat(problem.path("updatedBy").asString()).isEqualTo(SAVER.toString());
        assertThat(rows.row(id)).isEqualTo(before);
    }

    @Test
    void save_noReasonAndTextTooLong_should_answerOne422ListingBothAndWriteNothing() throws Exception {
        final JsonNode problem = assertProblem(save(HEARING, "\"0\"", draft(null, null, "x".repeat(10_001), "")),
                422, "RULES_FAILED");

        assertThat(problem.path("errors").findValuesAsString("code"))
                .containsExactly("TEXT_TOO_LONG", "REASON_REQUIRED");
        assertThat(rows.count()).isZero();
    }

    @Test
    void save_hearingNotFound_should_answer422HearingDayNotFound() throws Exception {
        final JsonNode problem = assertProblem(save(UUID.fromString("7f1c2a4e-0000-4000-8000-0000000000ff"),
                "\"0\"", draft("TESTING", null, "SYNTH-TEXT", "")), 422, "RULES_FAILED");

        assertThat(problem.path("errors").findValuesAsString("code")).containsExactly("HEARING_DAY_NOT_FOUND");
    }

    @Test
    void save_firstSaveAfterASubmit_should_startANewDraftFromTheLatestVersionDormant() throws Exception {
        final UUID submissionId = UUID.randomUUID();
        final UUID versionId = rows.insertSubmitted(HEARING, DAY, submissionId, 2, 6, SAVER, SAVED_AT);
        rows.insertEmail(submissionId, 2, UUID.randomUUID(), "FAILED_TO_SEND");
        final Map<String, Object> versionBefore = rows.row(versionId);

        final HttpResponse<String> response = save(HEARING, "\"6\"", draft("SYNTH_CODE", null, "SYNTH-TEXT", ""));

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("ETag")).hasValue("\"7\"");
        final JsonNode body = JSON.readTree(response.body());
        assertThat(body.path("draft").path("basedOnVersion").asInt()).isEqualTo(2);
        assertThat(body.path("submissionId").asString()).isEqualTo(submissionId.toString());
        final Map<String, Object> draft = jdbc.queryForMap("SELECT * FROM submission WHERE status = 'DRAFT'");
        assertThat(draft).containsEntry("based_on_id", versionId).containsEntry("row_version", 7)
                .containsEntry("submission_id", submissionId)
                .containsEntry("reason_for_use_text", "SYNTH-REASON-TEXT");
        assertThat(rows.row(versionId)).isEqualTo(versionBefore);
    }

    /**
     * The breach application: subject M1 (the master defendant of cases 1 and 3, both selected),
     * linked to cases 1 and 3, with its cloned offence (case 3's offence).
     */
    @Test
    void save_withAnApplication_should_storeItWithItsClonedOffenceAndAnswerIt() throws Exception {
        final String template =
                """
                {"reasonForUse":"TESTING",
                 "cases":[
                  {"caseId":"%1$s","defendants":[{"defendantId":"%2$s","selected":true,
                    "offences":[{"offenceId":"%3$s","number":"1","title":"SYNTH-TITLE","text":"SYNTH-CASE-1"}]}]},
                  {"caseId":"%4$s","defendants":[{"defendantId":"%5$s","selected":true,
                    "offences":[{"offenceId":"%6$s","number":"1","title":"SYNTH-TITLE","text":"SYNTH-CASE-3"}]}]}],
                 "applications":[{"applicationId":"%7$s","title":"SYNTH-APP","subjectDefendantId":"%5$s",
                   "linkedCaseIds":["%1$s","%4$s"],"text":"SYNTH-APP-TEXT",
                   "offences":[{"offenceId":"%6$s","number":"1","title":"SYNTH-TITLE","text":"SYNTH-CLONED"}]}]}
                """;
        final String body = template.formatted(CASE_1, CASE_1_DEFENDANT, CASE_1_OFFENCE, CASE_3, MASTER_DEFENDANT_1,
                CASE_3_OFFENCE, BREACH_APPLICATION);

        final HttpResponse<String> response = save(HEARING, "\"0\"", body);

        assertThat(response.statusCode()).isEqualTo(200);
        final JsonNode application = JSON.readTree(response.body()).path("draft").path("applications").path(0);
        assertThat(application.path("applicationId").asString()).isEqualTo(BREACH_APPLICATION.toString());
        assertThat(application.path("text").asString()).isEqualTo("SYNTH-APP-TEXT");
        assertThat(application.path("offences").path(0).path("text").asString()).isEqualTo("SYNTH-CLONED");
        final JsonNode stored = JSON.readTree(jdbc.queryForObject("SELECT content::text FROM submission",
                String.class)).path("applications").path(0);
        assertThat(stored.path("applicationId").asString()).isEqualTo(BREACH_APPLICATION.toString());
        assertThat(stored.path("subjectDefendantId").asString()).isEqualTo(MASTER_DEFENDANT_1.toString());
        assertThat(stored.path("linkedCaseIds").values()).extracting(JsonNode::asString)
                .containsExactly(CASE_1.toString(), CASE_3.toString());
        assertThat(stored.path("offences").path(0).path("offenceId").asString()).isEqualTo(CASE_3_OFFENCE.toString());
    }

    @Test
    void save_ifMatchZeroWhenADraftExists_should_answer409WithTheSaverAndLeaveTheRow() throws Exception {
        final UUID id = rows.insertDraft(HEARING, DAY, UUID.randomUUID(), null, 1, SAVER, SAVED_AT);
        final Map<String, Object> before = rows.row(id);

        final JsonNode problem = assertProblem(save(HEARING, "\"0\"", draft("TESTING", null, "SYNTH-TEXT", "")),
                409, "DRAFT_CHANGED");

        assertThat(problem.path("updatedBy").asString()).isEqualTo(SAVER.toString());
        assertThat(rows.count()).isOne();
        assertThat(rows.row(id)).isEqualTo(before);
    }

    @Test
    void save_firstSaveOnACrownCourtHearing_should_answer422NotMagistratesAndWriteNothing() throws Exception {
        hearingAnswers(HearingFixture.json().replace("\"jurisdictionType\": \"MAGISTRATES\"",
                "\"jurisdictionType\": \"CROWN\""));

        final JsonNode problem = assertProblem(save(HEARING, "\"0\"", draft("TESTING", null, "SYNTH-TEXT", "")),
                422, "RULES_FAILED");

        assertThat(problem.path("errors").findValuesAsString("code")).containsExactly("NOT_MAGISTRATES_HEARING");
        assertThat(rows.count()).isZero();
    }

    /** Neither the sitting day nor the court centre names a room. */
    @Test
    void save_dayWithoutACourtRoom_should_answer502CountItAndWriteNothing() throws Exception {
        hearingAnswers(HearingFixture.json().replace("\"" + COURT_ROOM + "\"", "null"));
        final double before = meterRegistry.counter(SubmissionService.COURT_ROOM_MISSING_COUNTER).count();

        assertProblem(save(HEARING, "\"0\"", draft("TESTING", null, "SYNTH-TEXT", "")), 502, "DEPENDENCY_FAILED");

        assertThat(meterRegistry.counter(SubmissionService.COURT_ROOM_MISSING_COUNTER).count()).isEqualTo(before + 1);
        assertThat(rows.count()).isZero();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
        "{\"cases\":[null]}",
        "{\"cases\":[{\"caseId\":\"%1$s\",\"defendants\":[null]}]}",
        "{\"cases\":[{\"caseId\":\"%1$s\",\"defendants\":[{\"defendantId\":\"%2$s\",\"selected\":true,"
                + "\"offences\":[null]}]}]}",
        "{\"applications\":[null]}",
        "{\"applications\":[{\"applicationId\":\"%3$s\",\"offences\":[null]}]}",
        "{\"applications\":[{\"applicationId\":\"%3$s\",\"linkedCaseIds\":[null]}]}"})
    void save_nullItemInAList_should_answer400AndWriteNothing(final String body) throws Exception {
        assertProblem(save(HEARING, "\"0\"", body.formatted(CASE_1, CASE_1_DEFENDANT, UUID.randomUUID())),
                400, "INVALID_REQUEST");

        assertThat(rows.count()).isZero();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("nulCharacters")
    void save_nulCharacterInAStoredText_should_answer400NotTheDatabaseError(final String field, final String body)
            throws Exception {
        assertProblem(save(HEARING, "\"0\"", body), 400, "INVALID_REQUEST");

        assertThat(rows.count()).isZero();
    }

    static Stream<Arguments> nulCharacters() {
        final String nul = "SYNTH\\u0000TEXT";
        return Stream.of(
                Arguments.of("offence text (jsonb)", draft("TESTING", null, nul, "")),
                Arguments.of("reasonForUse (column)", draft(nul, null, "SYNTH-TEXT", "")),
                Arguments.of("announcedTime", draft("TESTING", "1\\u0000", "SYNTH-TEXT", "")));
    }

    @Test
    void save_eachOutcome_should_countIt() throws Exception {
        final Map<String, Double> before = saveCounts();

        assertThat(save(HEARING, "\"0\"", draft("TESTING", null, "SYNTH-TEXT", "")).statusCode()).isEqualTo(200);
        assertThat(save(HEARING, "\"1\"", draft("TESTING", null, "SYNTH-TEXT", "")).statusCode()).isEqualTo(200);
        assertThat(save(HEARING, "\"1\"", draft("TESTING", null, "SYNTH-TEXT", "")).statusCode()).isEqualTo(409);
        assertThat(save(HEARING, "\"2\"", draft(null, null, "SYNTH-TEXT", "")).statusCode()).isEqualTo(422);
        assertThat(save(HEARING, "\"2\"", "{\"cases\":[null]}").statusCode()).isEqualTo(400);

        assertThat(saveCounts()).allSatisfy((outcome, count) ->
                assertThat(count).as(outcome).isEqualTo(before.get(outcome) + 1));
    }

    /**
     * TS-801 (NFR-001, AC-030 on the save path): whatever the outcome, no result text, title,
     * wording, name, address or URN reaches the logs. Request texts carry {@code SYNTH} markers; the
     * hearing fixture's names are {@code SampleFirst…}/{@code SampleLast…}, its URNs
     * {@code SYNTHURN…}, its wording and address "Synthetic …".
     */
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void save_anyOutcome_should_logNoPersonalOrResultData(final CapturedOutput output) throws Exception {
        assertThat(LoggerFactory.getLogger("org.hibernate.orm.jdbc.bind").isTraceEnabled()).isFalse();
        final String withRemoval =
                """
                {"reasonForUse":"TESTING","announcedTime":"SYNTH",
                 "cases":[{"caseId":"%s","caseUrn":"SYNTHURN0001","defendants":[{"defendantId":"%s",
                   "name":"SampleFirst1 SampleLast1","selected":true,"offences":[
                   {"offenceId":"%s","number":"1","title":"SYNTH-TITLE","wording":"SYNTH-WORDING","text":"SYNTH-KEPT"},
                   {"offenceId":"%s","number":"2","title":"SYNTH-TITLE","text":"SYNTH-REMOVED"}]}]}],
                 "applications":[]}
                """.formatted(CASE_1, CASE_1_DEFENDANT, CASE_1_OFFENCE, UUID.randomUUID());

        assertThat(save(HEARING, "\"0\"", withRemoval).statusCode()).isEqualTo(200);
        assertThat(save(HEARING, "\"0\"", withRemoval).statusCode()).isEqualTo(409);
        assertThat(save(HEARING, "\"1\"", draft(null, null, "SYNTH-LONG-" + "x".repeat(10_000), ""))
                .statusCode()).isEqualTo(422);
        assertThat(save(HEARING, "\"1\"", withRemoval.replace("\"selected\":true", "\"selected\":\"SYNTH-WRONG-TYPE\""))
                .statusCode()).isEqualTo(400);
        assertThat(save(HEARING, "\"1\"", draft("TESTING", null, "SYNTH-NUL\\u0000", "")).statusCode())
                .isEqualTo(400);
        WIREMOCK.stubFor(get(urlPathEqualTo(HEARING_URL + HEARING)).atPriority(0)
                .willReturn(aResponse().withStatus(500).withBody("SYNTH-HEARING-ERROR-BODY")));
        assertThat(save(HEARING, "\"1\"", withRemoval).statusCode()).isEqualTo(502);

        assertThat(output.getAll()).contains("Draft saved").containsIgnoringCase("removals")
                .doesNotContainIgnoringCase("synth").doesNotContainIgnoringCase("sample");
    }

    private Map<String, Double> saveCounts() {
        final Map<String, Double> counts = new TreeMap<>();
        for (final String outcome : List.of("created", "updated", "conflict", "rules_failed", "invalid")) {
            counts.put(outcome, meterRegistry.counter(SubmissionService.SAVES_COUNTER, "outcome", outcome).count());
        }
        return counts;
    }

    /** Overrides the default hearing answer for this test (reset before each test). */
    private static void hearingAnswers(final String body) {
        WIREMOCK.stubFor(get(urlPathEqualTo(HEARING_URL + HEARING)).atPriority(0)
                .willReturn(aResponse().withStatus(200)
                        .withHeader("Content-Type", "application/vnd.hearing.get.hearing+json").withBody(body)));
    }

    private HttpResponse<String> save(final UUID hearingId, final String ifMatch, final String body)
            throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port
                                + "/unstructured-drafts/hearings/" + hearingId + "/" + DAY + "/submission/draft"))
                        .PUT(HttpRequest.BodyPublishers.ofString(body))
                        .header("CJSCPPUID", CPR_USER)
                        .header("Content-Type", "application/json")
                        .header("If-Match", ifMatch)
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static String draft(final String reasonForUse, final String announcedTime, final String text,
                                final String extra) {
        final String template =
                """
                {%s%s"cases":[{"caseId":"%s","defendants":[{"defendantId":"%s","selected":true,
                  "offences":[{"offenceId":"%s","number":"1","title":"SYNTH-TITLE","text":"%s"}]}]}],
                 "applications":[]%s}
                """;
        return template.formatted(
                reasonForUse == null ? "" : "\"reasonForUse\":\"" + reasonForUse + "\",",
                announcedTime == null ? "" : "\"announcedTime\":\"" + announcedTime + "\",",
                CASE_1, CASE_1_DEFENDANT, CASE_1_OFFENCE, text, extra);
    }
}
