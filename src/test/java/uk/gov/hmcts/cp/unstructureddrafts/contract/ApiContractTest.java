package uk.gov.hmcts.cp.unstructureddrafts.contract;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.io.ClassPathResource;
import org.springframework.web.bind.annotation.RequestMapping;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.api.SendStatusApi;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.api.SubmissionApi;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.api.VersionsApi;

/**
 * Pins the API contract this service builds against (the {@code apiSpec} dependency, CRA-451). The
 * operations are the endpoints of the Low-Level Design, section 3.2. Moving to a contract version
 * that adds, removes or moves an operation fails here, so the change is seen and the matching
 * {@code ActionRoute} and authorisation rule are reviewed with it.
 */
class ApiContractTest {

    private static final Map<String, String> EXPECTED_OPERATIONS = Map.of(
        "getSubmission", "GET /hearings/{hearingId}/{hearingDay}/submission",
        "saveDraft", "PUT /hearings/{hearingId}/{hearingDay}/submission/draft",
        "discardDraftChanges", "DELETE /hearings/{hearingId}/{hearingDay}/submission/draft/changes",
        "getSubmissionById", "GET /submissions/{submissionId}",
        "submitVersion", "POST /hearings/{hearingId}/{hearingDay}/submission/versions",
        "getVersions", "GET /hearings/{hearingId}/{hearingDay}/submission/versions",
        "getVersion", "GET /hearings/{hearingId}/{hearingDay}/submission/versions/{version}",
        "getHearingSendStatus", "GET /hearings/{hearingId}/{hearingDay}/send-status",
        "getCourtListSendStatus", "GET /send-status");

    @Test
    void generated_interfaces_should_declare_exactly_the_designed_operations() {
        final Map<String, String> actual = new TreeMap<>();
        for (final Class<?> api : new Class<?>[] {SubmissionApi.class, VersionsApi.class, SendStatusApi.class}) {
            for (final Method method : api.getDeclaredMethods()) {
                final RequestMapping mapping = AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class);
                if (mapping != null) {
                    actual.put(method.getName(), mapping.method()[0] + " " + mapping.value()[0]);
                }
            }
        }

        assertThat(actual).containsExactlyInAnyOrderEntriesOf(EXPECTED_OPERATIONS);
    }

    @Test
    void openapi_document_should_be_on_the_classpath_for_the_audit_filter() {
        assertThat(new ClassPathResource("openapi/openapi-spec.yml").exists()).isTrue();
    }

    @Test
    void generated_interfaces_should_produce_plain_json_only() {
        final String[] produced = Arrays.stream(
                new Class<?>[] {SubmissionApi.class, VersionsApi.class, SendStatusApi.class})
            .flatMap(api -> Arrays.stream(api.getDeclaredMethods()))
            .map(method -> AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class))
            .filter(mapping -> mapping != null)
            .flatMap(mapping -> Arrays.stream(mapping.produces()))
            .distinct()
            .toArray(String[]::new);

        // ActionHeaderFilter refuses vendor media types, so the contract must not declare any.
        assertThat(produced).isNotEmpty().noneMatch(type -> type.contains("vnd."));
    }
}
