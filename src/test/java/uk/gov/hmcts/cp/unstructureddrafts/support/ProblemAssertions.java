package uk.gov.hmcts.cp.unstructureddrafts.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Checks an HTTP response is an RFC 9457 problem as the contract defines it (AC-047):
 * {@code application/problem+json}, {@code type}, {@code title}, {@code status} and {@code code}.
 */
public final class ProblemAssertions {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private ProblemAssertions() {
    }

    /**
     * Asserts the response is the problem for the status and code, and returns its body.
     *
     * @param response the response, read as a string
     * @param status the expected HTTP status
     * @param code the expected contract code
     * @return the problem body, for further checks
     */
    public static JsonNode assertProblem(final HttpResponse<String> response, final int status, final String code) {
        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
                type -> assertThat(type).startsWith("application/problem+json"));
        final JsonNode body = JSON.readTree(response.body());
        assertThat(body.path("type").asString()).isEqualTo("about:blank");
        assertThat(body.path("title").asString()).isEqualTo(HttpStatus.valueOf(status).getReasonPhrase());
        assertThat(body.path("status").asInt()).isEqualTo(status);
        assertThat(body.path("code").asString()).isEqualTo(code);
        assertThat(body.has("trace")).isFalse();
        assertThat(body.has("exception")).isFalse();
        return body;
    }
}
