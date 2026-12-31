package uk.gov.hmcts.cp.unstructureddrafts.integration;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.exactly;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_1;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_1_DEFENDANT;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_1_OFFENCE;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_2;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_2_DEFENDANT_A;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_2_DEFENDANT_A_OFFENCE;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_3;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_3_DEFENDANT;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_3_OFFENCE;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.DAY;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.HEARING;
import static uk.gov.hmcts.cp.unstructureddrafts.support.ProblemAssertions.assertProblem;

import com.github.tomakehurst.wiremock.WireMockServer;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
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
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture;
import uk.gov.hmcts.cp.unstructureddrafts.support.PostgresTestConfiguration;
import uk.gov.hmcts.cp.unstructureddrafts.support.SubmissionRows;

/**
 * The round trip (CRA-503, Story 7): what {@code saveDraft} answers is what {@code getSubmission}
 * then loads, in the order sent, filtered against the hearing as it is at each call; and both
 * operations refuse an unadmitted or anonymous caller before the hearing or the database is used.
 * Everything is driven through the API: the real filter chain, Postgres, and the WireMock hearing
 * and usersgroups stubs ({@code docker/wiremock}).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(PostgresTestConfiguration.class)
class RoundTripIT {

    private static final String PERMISSIONS =
            "/usersgroups-query-api/query/api/rest/usersgroups/users/logged-in-user/permissions";
    private static final String HEARING_URL = "/hearing-query-api/query/api/rest/hearing/hearings/";
    private static final String CPR_USER = "11111111-1111-4111-8111-111111111111";
    private static final String SYSTEM_USER = "22222222-2222-4222-8222-222222222222";
    private static final String OTHER_USER = "33333333-3333-4333-8333-333333333333";
    private static final UUID CASE_2_OFFENCE_2 = UUID.fromString("9ad3b3b2-2382-4be9-ac34-34dbcf5d32f5");
    private static final UUID CASE_2_OFFENCE_3 = UUID.fromString("27bbb808-0a32-42d9-bb61-98e4cef73250");
    private static final UUID NOT_IN_HEARING = UUID.fromString("00000000-0000-4000-8000-0000000000ff");
    private static final String DRAFT = "draft";
    private static final String CASES = "cases";
    private static final String CASE_ID = "caseId";
    private static final String ETAG = "ETag";
    private static final String NO_USER = null;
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
        WIREMOCK.resetRequests();
        new SubmissionRows(jdbc, transactionManager).truncate();
    }

    /** TS-701 to TS-705, AC-019, T-7-1: load, save, load, save, stale save. */
    @Test
    void roundTrip_loadSaveLoadSaveStale_should_loadExactlyWhatWasSaved() throws Exception {
        final HttpResponse<String> nothingSaved = load(CPR_USER);
        assertThat(nothingSaved.statusCode()).isEqualTo(200);
        assertThat(nothingSaved.headers().firstValue(ETAG)).hasValue("\"0\"");
        assertThat(JSON.readTree(nothingSaved.body()).path("submissionStatus").asString()).isEqualTo("NOT_STARTED");

        final HttpResponse<String> first = save(CPR_USER, "\"0\"", body("SYNTH-FIRST"));
        assertThat(first.statusCode()).isEqualTo(200);
        assertThat(first.headers().firstValue(ETAG)).hasValue("\"1\"");
        final JsonNode saved = JSON.readTree(first.body());
        assertThat(saved.path(DRAFT).path("updatedBy").asString()).isEqualTo(CPR_USER);
        assertThat(saved.path(DRAFT).path("priority").asString()).isEqualTo("URGENT");

        final HttpResponse<String> loaded = load(CPR_USER);
        assertThat(loaded.statusCode()).isEqualTo(200);
        assertThat(loaded.headers().firstValue(ETAG)).hasValue("\"1\"");
        // The whole answer: draft (updatedAt included), submissionId, rules, hasUnsubmittedChanges
        assertThat(JSON.readTree(loaded.body())).isEqualTo(saved);

        final HttpResponse<String> second = save(CPR_USER, "\"1\"", body("SYNTH-SECOND"));
        assertThat(second.statusCode()).isEqualTo(200);
        assertThat(second.headers().firstValue(ETAG)).hasValue("\"2\"");
        final HttpResponse<String> reloaded = load(CPR_USER);
        assertThat(reloaded.headers().firstValue(ETAG)).hasValue("\"2\"");
        assertThat(JSON.readTree(reloaded.body())).isEqualTo(JSON.readTree(second.body()));
        assertThat(firstOffenceText(JSON.readTree(reloaded.body()))).isEqualTo("SYNTH-SECOND");

        final Map<String, Object> before = jdbc.queryForMap("SELECT * FROM submission");
        final HttpResponse<String> stale = save(CPR_USER, "\"1\"", body("SYNTH-STALE"));
        assertProblem(stale, 409, "DRAFT_CHANGED");
        assertThat(jdbc.queryForMap("SELECT * FROM submission")).isEqualTo(before).containsEntry("row_version", 2);
    }

    /** AC-023, TS-707, T-7-1: the order sent survives; the hearing dropping a case filters it, then removes it. */
    @Test
    void roundTrip_reorderedTreeAndHearingDropsACase_should_keepOrderFilterOnLoadAndRemoveOnSave()
            throws Exception {
        final String reordered = reorderedDraft();
        final HttpResponse<String> saved = save(CPR_USER, "\"0\"", reordered);
        assertThat(saved.statusCode()).isEqualTo(200);
        final JsonNode savedBody = JSON.readTree(saved.body());
        assertThat(caseIds(savedBody)).containsExactly(CASE_3.toString(), CASE_2.toString(), CASE_1.toString());
        assertThat(offenceIds(savedBody.path(DRAFT).path(CASES).get(1))).containsExactly(
                CASE_2_OFFENCE_3.toString(), CASE_2_DEFENDANT_A_OFFENCE.toString(), CASE_2_OFFENCE_2.toString());
        assertThat(JSON.readTree(load(CPR_USER).body())).isEqualTo(savedBody);

        hearingAnswers(hearingWithout(CASE_3));
        final Map<String, Object> before = jdbc.queryForMap("SELECT * FROM submission");
        final JsonNode filtered = JSON.readTree(load(CPR_USER).body());
        assertThat(caseIds(filtered)).containsExactly(CASE_2.toString(), CASE_1.toString());
        assertThat(offenceIds(filtered.path(DRAFT).path(CASES).get(0))).containsExactly(
                CASE_2_OFFENCE_3.toString(), CASE_2_DEFENDANT_A_OFFENCE.toString(), CASE_2_OFFENCE_2.toString());
        assertThat(jdbc.queryForMap("SELECT * FROM submission")).isEqualTo(before);

        assertThat(save(CPR_USER, "\"1\"", reordered).statusCode()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT content::text FROM submission", String.class))
                .doesNotContain(CASE_3.toString()).contains(CASE_2.toString(), CASE_1.toString());
    }

    /** TS-706: an item the hearing does not hold is in neither the save answer nor the later load. */
    @Test
    void roundTrip_saveWithItemNotInHearing_should_matchLaterLoad() throws Exception {
        final String withUnknown =
                """
                {"reasonForUse":"TESTING","cases":[{"caseId":"%s","defendants":[{"defendantId":"%s","selected":true,
                  "offences":[{"offenceId":"%s","number":"1","title":"SYNTH-TITLE","text":"SYNTH-KEPT"},
                              {"offenceId":"%s","number":"2","title":"SYNTH-TITLE","text":"SYNTH-GONE"}]}]}],
                 "applications":[]}
                """.formatted(CASE_1, CASE_1_DEFENDANT, CASE_1_OFFENCE, NOT_IN_HEARING);

        final HttpResponse<String> saved = save(CPR_USER, "\"0\"", withUnknown);

        assertThat(saved.statusCode()).isEqualTo(200);
        assertThat(saved.body()).doesNotContain(NOT_IN_HEARING.toString());
        assertThat(JSON.readTree(load(CPR_USER).body())).isEqualTo(JSON.readTree(saved.body()));
    }

    /** AC-049: unadmitted (403) and anonymous (401) callers reach neither the hearing nor the database. */
    @Test
    void bothOperations_unadmittedOrAnonymousCaller_should_beRefusedBeforeHearingAndDatabase() throws Exception {
        assertThat(load(OTHER_USER).statusCode()).isEqualTo(403);
        assertThat(save(OTHER_USER, "\"0\"", body("SYNTH-TEXT")).statusCode()).isEqualTo(403);
        assertThat(load(NO_USER).statusCode()).isEqualTo(401);
        assertThat(save(NO_USER, "\"0\"", body("SYNTH-TEXT")).statusCode()).isEqualTo(401);

        WIREMOCK.verify(exactly(0), getRequestedFor(urlPathEqualTo(HEARING_URL + HEARING)));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM submission", Integer.class)).isZero();
    }

    /** AC-049: a System Users member runs both operations. */
    @Test
    void bothOperations_systemUser_should_run() throws Exception {
        assertThat(load(SYSTEM_USER).statusCode()).isEqualTo(200);
        final HttpResponse<String> saved = save(SYSTEM_USER, "\"0\"", body("SYNTH-TEXT"));
        assertThat(saved.statusCode()).isEqualTo(200);
        assertThat(JSON.readTree(saved.body()).path(DRAFT).path("updatedBy").asString()).isEqualTo(SYSTEM_USER);
    }

    private static String body(final String text) {
        final String template =
                """
                {"reasonForUse":"TESTING","priority":"URGENT","announcedTime":"10:45",
                 "cases":[{"caseId":"%s","defendants":[{"defendantId":"%s","selected":true,
                   "offences":[{"offenceId":"%s","number":"1","title":"SYNTH-TITLE","text":"%s"}]}]}],
                 "applications":[]}
                """;
        return template.formatted(CASE_1, CASE_1_DEFENDANT, CASE_1_OFFENCE, text);
    }

    /** Cases [C3, C2, C1]; case 2's defendant A offences [O3, O1, O2]. */
    private static String reorderedDraft() {
        final String template =
                """
                {"reasonForUse":"TESTING","cases":[
                  {"caseId":"%s","defendants":[{"defendantId":"%s","selected":true,
                    "offences":[{"offenceId":"%s","number":"1","title":"SYNTH-TITLE","text":"SYNTH-C3"}]}]},
                  {"caseId":"%s","defendants":[{"defendantId":"%s","selected":true,"offences":[
                    {"offenceId":"%s","number":"3","title":"SYNTH-TITLE","text":"SYNTH-O3"},
                    {"offenceId":"%s","number":"1","title":"SYNTH-TITLE","text":"SYNTH-O1"},
                    {"offenceId":"%s","number":"2","title":"SYNTH-TITLE","text":"SYNTH-O2"}]}]},
                  {"caseId":"%s","defendants":[{"defendantId":"%s","selected":true,
                    "offences":[{"offenceId":"%s","number":"1","title":"SYNTH-TITLE","text":"SYNTH-C1"}]}]}],
                 "applications":[]}
                """;
        return template.formatted(CASE_3, CASE_3_DEFENDANT, CASE_3_OFFENCE,
                CASE_2, CASE_2_DEFENDANT_A, CASE_2_OFFENCE_3, CASE_2_DEFENDANT_A_OFFENCE, CASE_2_OFFENCE_2,
                CASE_1, CASE_1_DEFENDANT, CASE_1_OFFENCE);
    }

    /** The sample hearing without one prosecution case. */
    private static String hearingWithout(final UUID caseId) {
        final ObjectNode root = (ObjectNode) JSON.readTree(HearingFixture.json());
        final ArrayNode cases = (ArrayNode) root.path("hearing").path("prosecutionCases");
        for (int i = cases.size() - 1; i >= 0; i--) {
            if (caseId.toString().equals(cases.get(i).path("id").asString())) {
                cases.remove(i);
            }
        }
        return JSON.writeValueAsString(root);
    }

    private static void hearingAnswers(final String body) {
        WIREMOCK.stubFor(get(urlPathEqualTo(HEARING_URL + HEARING)).atPriority(0)
                .willReturn(aResponse().withStatus(200)
                        .withHeader("Content-Type", "application/vnd.hearing.get.hearing+json").withBody(body)));
    }

    private static List<String> caseIds(final JsonNode body) {
        final List<String> ids = new ArrayList<>();
        body.path(DRAFT).path(CASES).forEach(item -> ids.add(item.path(CASE_ID).asString()));
        return ids;
    }

    private static List<String> offenceIds(final JsonNode item) {
        final List<String> ids = new ArrayList<>();
        item.path("defendants").get(0).path("offences").forEach(offence -> ids.add(offence.path("offenceId").asString()));
        return ids;
    }

    private static String firstOffenceText(final JsonNode body) {
        return body.path(DRAFT).path(CASES).get(0).path("defendants").get(0).path("offences").get(0)
                .path("text").asString();
    }

    private HttpResponse<String> load(final String user) throws Exception {
        final HttpRequest.Builder request = HttpRequest.newBuilder(uri("")).GET();
        return http.send(withUser(request, user).build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> save(final String user, final String ifMatch, final String body) throws Exception {
        final HttpRequest.Builder request = HttpRequest.newBuilder(uri("/draft"))
                .PUT(HttpRequest.BodyPublishers.ofString(body))
                .header("Content-Type", "application/json")
                .header("If-Match", ifMatch);
        return http.send(withUser(request, user).build(), HttpResponse.BodyHandlers.ofString());
    }

    private static HttpRequest.Builder withUser(final HttpRequest.Builder request, final String user) {
        return user == null ? request : request.header("CJSCPPUID", user);
    }

    private URI uri(final String suffix) {
        return URI.create("http://localhost:" + port + "/unstructured-drafts/hearings/" + HEARING + "/" + DAY
                + "/submission" + suffix);
    }
}
