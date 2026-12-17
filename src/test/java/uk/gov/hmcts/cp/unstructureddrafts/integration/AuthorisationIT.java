package uk.gov.hmcts.cp.unstructureddrafts.integration;

import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import uk.gov.hmcts.cp.unstructureddrafts.support.PostgresTestConfiguration;

/**
 * The service starts with the real authorisation filter, reports ready without a user, and refuses
 * a business request outside the contract's routes: 401 without CJSCPPUID, 403 with it, and 406 for
 * a vendor media type before authorisation runs. The contract's operations are in
 * {@link StubControllersIT}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(PostgresTestConfiguration.class)
class AuthorisationIT {

    private static final String PERMISSIONS =
            "/usersgroups-query-api/query/api/rest/usersgroups/users/logged-in-user/permissions";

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

    private HttpResponse<String> call(final String path, final String user, final String accept) throws Exception {
        final HttpRequest.Builder request = HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + "/unstructured-drafts" + path)).GET();
        if (user != null) {
            request.header("CJSCPPUID", user);
        }
        if (accept != null) {
            request.header("Accept", accept);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void readiness_should_be_up_without_a_user() throws Exception {
        final HttpResponse<String> response = call("/actuator/health/readiness", null, null);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("UP");
    }

    @Test
    void a_business_request_without_a_user_should_be_refused_with_401() throws Exception {
        assertThat(call("/hearings/any", null, null).statusCode()).isEqualTo(401);
    }

    @Test
    void a_business_request_with_a_user_should_be_refused_with_403_when_no_route_names_it() throws Exception {
        assertThat(call("/hearings/any", UUID.randomUUID().toString(), null).statusCode()).isEqualTo(403);
    }

    @Test
    void a_business_request_naming_a_vendor_media_type_should_be_refused_with_406() throws Exception {
        final HttpResponse<String> response = call("/hearings/any", UUID.randomUUID().toString(),
                "application/vnd.unstructureddrafts.anything+json");

        assertThat(response.statusCode()).isEqualTo(406);
    }
}
