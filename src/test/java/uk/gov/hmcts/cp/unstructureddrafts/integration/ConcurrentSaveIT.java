package uk.gov.hmcts.cp.unstructureddrafts.integration;

import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_1;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_1_DEFENDANT;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.CASE_1_OFFENCE;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.DAY;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.HEARING;

import com.github.tomakehurst.wiremock.WireMockServer;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.stubbing.Answer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.cp.unstructureddrafts.services.SubmissionWriter;
import uk.gov.hmcts.cp.unstructureddrafts.support.PostgresTestConfiguration;
import uk.gov.hmcts.cp.unstructureddrafts.support.SubmissionRows;

/**
 * Two saves of the same day at once (AC-014, AC-017, FR-016; TS-543, TS-544, TS-548). The writer is
 * a spy that holds each save on a two-party barrier just before its write, so both requests have
 * passed every check (and read the same day) before either writes: the race happens on every run.
 * Exactly one save wins; the other gets 409 {@code DRAFT_CHANGED}, never 500.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(PostgresTestConfiguration.class)
class ConcurrentSaveIT {

    private static final String PERMISSIONS =
            "/usersgroups-query-api/query/api/rest/usersgroups/users/logged-in-user/permissions";
    private static final String CPR_USER = "11111111-1111-4111-8111-111111111111";
    private static final String SYSTEM_USER = "22222222-2222-4222-8222-222222222222";
    private static final UUID SAVER = UUID.fromString("9a2e0000-0000-4000-8000-000000000071");
    private static final Instant SAVED_AT = Instant.parse("2026-12-01T09:00:00Z");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String BODY =
            """
            {"reasonForUse":"TESTING","cases":[{"caseId":"%s","defendants":[{"defendantId":"%s","selected":true,
              "offences":[{"offenceId":"%s","number":"1","title":"SYNTH-TITLE","text":"SYNTH-TEXT"}]}]}],
             "applications":[]}
            """.formatted(CASE_1, CASE_1_DEFENDANT, CASE_1_OFFENCE);

    static final WireMockServer WIREMOCK = new WireMockServer(options().dynamicPort()
            .usingFilesUnderDirectory("docker/wiremock"));

    @LocalServerPort
    private int port;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @MockitoSpyBean
    private SubmissionWriter submissionWriter;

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
        final CyclicBarrier bothChecked = new CyclicBarrier(2);
        final Answer<Object> afterBoth = invocation -> {
            bothChecked.await(10, TimeUnit.SECONDS);
            return invocation.callRealMethod();
        };
        doAnswer(afterBoth).when(submissionWriter).insertDraft(any(), any(), any(), any());
        doAnswer(afterBoth).when(submissionWriter).updateDraft(any(), any(), anyInt(), any());
    }

    @Test
    void saveDraft_twoFirstSavesAtOnce_should_admitOneAndRefuseOther() throws Exception {
        final List<HttpResponse<String>> responses = saveTogether("\"0\"");

        final HttpResponse<String> winner = only(responses, 200);
        assertThat(winner.headers().firstValue("ETag")).hasValue("\"1\"");
        final JsonNode refused = JSON.readTree(only(responses, 409).body());
        assertThat(refused.path("code").asString()).isEqualTo("DRAFT_CHANGED");
        assertThat(refused.path("updatedBy").asString())
                .isEqualTo(JSON.readTree(winner.body()).path("draft").path("updatedBy").asString());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM submission WHERE status = 'DRAFT'", Integer.class))
                .isOne();
        assertThat(rows.count()).isOne();
    }

    @Test
    void saveDraft_twoLaterSavesAtOnce_should_admitOneAndRefuseOther() throws Exception {
        final UUID id = rows.insertDraft(HEARING, DAY, UUID.randomUUID(), null, 4, SAVER, SAVED_AT);

        final List<HttpResponse<String>> responses = saveTogether("\"4\"");

        assertThat(only(responses, 200).headers().firstValue("ETag")).hasValue("\"5\"");
        assertThat(JSON.readTree(only(responses, 409).body()).path("code").asString()).isEqualTo("DRAFT_CHANGED");
        assertThat(rows.row(id)).containsEntry("row_version", 5);
    }

    /** Dormant (Story 5B): version 2 is the latest, no draft; both start a draft from it at once. */
    @Test
    void saveDraft_twoFirstSavesAfterSubmitAtOnce_should_admitOne() throws Exception {
        final UUID submissionId = UUID.randomUUID();
        rows.insertSubmitted(HEARING, DAY, submissionId, 2, 6, SAVER, SAVED_AT);

        final List<HttpResponse<String>> responses = saveTogether("\"6\"");

        assertThat(only(responses, 200).headers().firstValue("ETag")).hasValue("\"7\"");
        assertThat(JSON.readTree(only(responses, 409).body()).path("code").asString()).isEqualTo("DRAFT_CHANGED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM submission WHERE status = 'DRAFT' AND submission_id = ?",
                Integer.class, submissionId)).isOne();
    }

    /** The CPR user and the System user save the same day with the same If-Match, in parallel. */
    private List<HttpResponse<String>> saveTogether(final String ifMatch) {
        final List<CompletableFuture<HttpResponse<String>>> saves = List.of(
                http.sendAsync(request(CPR_USER, ifMatch), HttpResponse.BodyHandlers.ofString()),
                http.sendAsync(request(SYSTEM_USER, ifMatch), HttpResponse.BodyHandlers.ofString()));
        final List<HttpResponse<String>> responses = saves.stream().map(CompletableFuture::join).toList();
        assertThat(responses).extracting(HttpResponse::statusCode).containsExactlyInAnyOrder(200, 409);
        return responses;
    }

    private static HttpResponse<String> only(final List<HttpResponse<String>> responses, final int status) {
        return responses.stream().filter(response -> response.statusCode() == status).findFirst().orElseThrow();
    }

    private HttpRequest request(final String user, final String ifMatch) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port
                        + "/unstructured-drafts/hearings/" + HEARING + "/" + DAY + "/submission/draft"))
                .PUT(HttpRequest.BodyPublishers.ofString(BODY))
                .header("CJSCPPUID", user)
                .header("Content-Type", "application/json")
                .header("If-Match", ifMatch)
                .build();
    }
}
