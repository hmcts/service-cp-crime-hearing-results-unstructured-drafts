package uk.gov.hmcts.cp.unstructureddrafts.integration;

import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static uk.gov.hmcts.cp.unstructureddrafts.support.ProblemAssertions.assertProblem;

import com.github.tomakehurst.wiremock.WireMockServer;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import uk.gov.hmcts.cp.unstructureddrafts.support.PostgresTestConfiguration;

/**
 * Every operation of the API contract, through the real filter chain: its route and rule admit the
 * users the LLD allows (section 4.9), and its stub controller answers 501 Not Implemented (CRA-475),
 * except {@code getSubmission}, implemented in CRA-499 (its behaviour is in {@code GetSubmissionIT}).
 * Argument binding runs before a stub answers, so a request the generated interface cannot bind
 * gets its problem instead: 428 for a save without {@code If-Match}, 400 for a malformed path
 * (CRA-495). The users are the WireMock usersgroups stubs in {@code docker/wiremock}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(PostgresTestConfiguration.class)
class StubControllersIT {

    private static final String PERMISSIONS =
            "/usersgroups-query-api/query/api/rest/usersgroups/users/logged-in-user/permissions";

    /** Holds "Send results to admin (CPR)". */
    private static final String CPR_USER = "11111111-1111-4111-8111-111111111111";
    /** A member of System Users. */
    private static final String SYSTEM_USER = "22222222-2222-4222-8222-222222222222";
    /** Any other user: no permissions (the default stub). */
    private static final String OTHER_USER = "33333333-3333-4333-8333-333333333333";

    private static final String HEARING_DAY = "/hearings/7f1c2a4e-0000-4000-8000-000000000001/2026-12-01";
    private static final String DRAFT_CONTENT = "{\"cases\":[],\"applications\":[]}";

    static final WireMockServer WIREMOCK = new WireMockServer(options().dynamicPort()
            .usingFilesUnderDirectory("docker/wiremock"));

    @LocalServerPort
    private int port;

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
    static void usersgroups(final DynamicPropertyRegistry registry) {
        registry.add("authz.http.identity-url-template", () -> WIREMOCK.baseUrl() + PERMISSIONS);
        registry.add("cqrs.client.base-url", WIREMOCK::baseUrl);
    }

    private int call(final String method, final String path, final String user) throws Exception {
        return send(method, path, user, true).statusCode();
    }

    private HttpResponse<String> send(final String method, final String path, final String user,
                                      final boolean withIfMatch) throws Exception {
        final boolean hasBody = "PUT".equals(method) || "POST".equals(method);
        final HttpRequest.Builder request = HttpRequest.newBuilder(
                        URI.create("http://localhost:" + port + "/unstructured-drafts" + path))
                .method(method, hasBody
                        ? HttpRequest.BodyPublishers.ofString(DRAFT_CONTENT)
                        : HttpRequest.BodyPublishers.noBody())
                .header("CJSCPPUID", user)
                .header("Content-Type", "application/json");
        if (withIfMatch) {
            request.header("If-Match", "\"0\"");
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    @ParameterizedTest
    @CsvSource({
        "DELETE, /submission/draft",
        "POST,   /submission/versions",
        "GET,    /submission/versions",
        "GET,    /submission/versions/2"})
    void callCprOperation_by_each_user_should_answer_501_when_admitted_and_403_otherwise(final String method,
                                                                                   final String path)
            throws Exception {
        assertThat(call(method, HEARING_DAY + path, CPR_USER)).isEqualTo(501);
        assertThat(call(method, HEARING_DAY + path, SYSTEM_USER)).isEqualTo(501);
        assertThat(call(method, HEARING_DAY + path, OTHER_USER)).isEqualTo(403);
    }

    @Test
    void loadSubmission_by_each_user_should_answer_200_when_admitted_and_403_otherwise() throws Exception {
        assertThat(call("GET", HEARING_DAY + "/submission", CPR_USER)).isEqualTo(200);
        assertThat(call("GET", HEARING_DAY + "/submission", SYSTEM_USER)).isEqualTo(200);
        assertThat(call("GET", HEARING_DAY + "/submission", OTHER_USER)).isEqualTo(403);
    }

    @Test
    void saveDraft_emptyTree_by_each_user_should_answer_400_when_admitted_and_403_otherwise() throws Exception {
        assertProblem(send("PUT", HEARING_DAY + "/submission/draft", CPR_USER, true), 400, "INVALID_REQUEST");
        assertProblem(send("PUT", HEARING_DAY + "/submission/draft", SYSTEM_USER, true), 400, "INVALID_REQUEST");
        assertThat(call("PUT", HEARING_DAY + "/submission/draft", OTHER_USER)).isEqualTo(403);
    }

    @ParameterizedTest
    @CsvSource({
        HEARING_DAY + "/send-status",
        "/send-status?courtCentreId=c0000000-0000-4000-8000-000000000001&date=2026-12-01"})
    void callSendStatus_by_any_identified_user_should_answer_501(final String path) throws Exception {
        assertThat(call("GET", path, OTHER_USER)).isEqualTo(501);
        assertThat(call("GET", path, CPR_USER)).isEqualTo(501);
    }

    @Test
    void saveDraft_ifMatchMissing_should_answer428PreconditionRequiredForAdmittedUsers() throws Exception {
        assertProblem(send("PUT", HEARING_DAY + "/submission/draft", CPR_USER, false), 428, "PRECONDITION_REQUIRED");
        assertProblem(send("PUT", HEARING_DAY + "/submission/draft", SYSTEM_USER, false), 428,
                "PRECONDITION_REQUIRED");
    }

    @Test
    void saveDraft_ifMatchMissingForUnadmittedUser_should_stillAnswer403() throws Exception {
        assertThat(send("PUT", HEARING_DAY + "/submission/draft", OTHER_USER, false).statusCode()).isEqualTo(403);
    }

    @ParameterizedTest
    @CsvSource({
        "GET, /hearings/not-a-uuid/2026-12-01/submission",
        "GET, /hearings/7f1c2a4e-0000-4000-8000-000000000001/2026-13-01/submission",
        "PUT, /hearings/not-a-uuid/2026-12-01/submission/draft"})
    void callSubmissionOperation_malformedPath_should_answer400InvalidRequest(final String method, final String path)
            throws Exception {
        assertProblem(send(method, path, CPR_USER, true), 400, "INVALID_REQUEST");
    }
}
