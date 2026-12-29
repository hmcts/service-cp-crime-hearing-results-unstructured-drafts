package uk.gov.hmcts.cp.unstructureddrafts.integration;

import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_1;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_1_DEFENDANT;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_1_OFFENCE;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.COURT_CENTRE;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.COURT_ROOM;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.DAY;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.HEARING;
import static uk.gov.hmcts.cp.unstructureddrafts.support.ProblemAssertions.assertProblem;

import com.github.tomakehurst.wiremock.WireMockServer;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Time;
import java.time.Instant;
import java.time.LocalTime;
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
 * {@code saveDraft} end to end (CRA-501, and the dormant first save after a submit, CRA-502): the
 * real filter chain, Postgres, and hearing answered by the WireMock stub ({@code docker/wiremock}).
 * Submitted versions are seeded with SQL, as the API cannot create them yet.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(PostgresTestConfiguration.class)
class SaveDraftIT {

    private static final String PERMISSIONS =
            "/usersgroups-query-api/query/api/rest/usersgroups/users/logged-in-user/permissions";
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
