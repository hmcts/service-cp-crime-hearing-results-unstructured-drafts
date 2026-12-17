package uk.gov.hmcts.cp.unstructureddrafts.integration;

import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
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
 * users the LLD allows (section 4.9), and its stub controller answers 501 Not Implemented (CRA-475).
 * The users are the WireMock usersgroups stubs in {@code docker/wiremock}.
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
    private static final String DRAFT_CONTENT = "{\"hearings\":[{\"hearingId\":"
            + "\"7f1c2a4e-0000-4000-8000-000000000001\",\"origin\":\"HEARING\",\"cases\":[],\"applications\":[]}]}";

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
    }

    private int call(final String method, final String path, final String user) throws Exception {
        final boolean hasBody = "PUT".equals(method) || "POST".equals(method);
        final HttpRequest request = HttpRequest.newBuilder(
                        URI.create("http://localhost:" + port + "/unstructured-drafts" + path))
                .method(method, hasBody
                        ? HttpRequest.BodyPublishers.ofString(DRAFT_CONTENT)
                        : HttpRequest.BodyPublishers.noBody())
                .header("CJSCPPUID", user)
                .header("Content-Type", "application/json")
                .header("If-Match", "\"0\"")
                .build();
        return http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    @ParameterizedTest
    @CsvSource({
        "GET,    /submission",
        "PUT,    /submission/draft",
        "DELETE, /submission/draft/changes",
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

    @ParameterizedTest
    @CsvSource({CPR_USER + ",501", SYSTEM_USER + ",501", OTHER_USER + ",403"})
    void callSubmissionById_by_each_user_should_answer_501_when_admitted_and_403_otherwise(final String user,
                                                                                         final int status)
            throws Exception {
        assertThat(call("GET", "/submissions/5e440000-0000-4000-8000-000000000051", user)).isEqualTo(status);
    }

    @ParameterizedTest
    @CsvSource({
        HEARING_DAY + "/send-status",
        "/send-status?courtCentreId=c0000000-0000-4000-8000-000000000001&date=2026-12-01"})
    void callSendStatus_by_any_identified_user_should_answer_501(final String path) throws Exception {
        assertThat(call("GET", path, OTHER_USER)).isEqualTo(501);
        assertThat(call("GET", path, CPR_USER)).isEqualTo(501);
    }
}
