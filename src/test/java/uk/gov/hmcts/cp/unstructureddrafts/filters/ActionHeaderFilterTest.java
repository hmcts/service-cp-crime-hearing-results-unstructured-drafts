package uk.gov.hmcts.cp.unstructureddrafts.filters;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import uk.gov.moj.cpp.authz.http.config.HttpAuthzProperties;

class ActionHeaderFilterTest {

    private static final String CONTEXT_PATH = "/unstructured-drafts";
    private static final String ACTION = "CPP-ACTION";
    private static final String READ_THINGS = "unstructureddrafts.read-things";
    private static final String WRITE_THING = "unstructureddrafts.write-thing";

    /** Routes standing in for the service's own, so the filter's behaviour is tested apart from the contract. */
    private static final List<ActionRoute> ROUTES = List.of(
            new ActionRoute(Set.of("GET", "HEAD"), Pattern.compile("/things"), READ_THINGS),
            new ActionRoute(Set.of("PUT"), Pattern.compile("/things/[^/]+"), WRITE_THING));

    private final ActionHeaderFilter filter = new ActionHeaderFilter(properties(List.of("/actuator", "/error")), ROUTES);

    private final MockHttpServletResponse response = new MockHttpServletResponse();

    private static HttpAuthzProperties properties(final List<String> excludePathPrefixes) {
        final HttpAuthzProperties properties = new HttpAuthzProperties();
        properties.setExcludePathPrefixes(excludePathPrefixes);
        return properties;
    }

    private static MockHttpServletRequest request(final String method, final String path) {
        final MockHttpServletRequest request = new MockHttpServletRequest(method, CONTEXT_PATH + path);
        request.setContextPath(CONTEXT_PATH);
        request.setServletPath(path);
        return request;
    }

    private HttpServletRequest pass(final MockHttpServletRequest request) throws Exception {
        return pass(filter, request);
    }

    private HttpServletRequest pass(final ActionHeaderFilter target, final MockHttpServletRequest request)
            throws Exception {
        final AtomicReference<HttpServletRequest> seen = new AtomicReference<>();
        target.doFilter(request, response, (req, res) -> seen.set((HttpServletRequest) req));
        return seen.get();
    }

    private static ActionHeaderFilter production() {
        return new ActionHeaderFilter(new StaticListableBeanFactory().getBeanProvider(HttpAuthzProperties.class));
    }

    @ParameterizedTest
    @CsvSource({
        "GET,    /hearings/h1/2026-12-01/submission,                unstructured-drafts.get-submission",
        "PUT,    /hearings/h1/2026-12-01/submission/draft,          unstructured-drafts.save-draft",
        "DELETE, /hearings/h1/2026-12-01/submission/draft/changes,  unstructured-drafts.discard-draft-changes",
        "GET,    /submissions/s1,                                   unstructured-drafts.get-submission-by-id",
        "POST,   /hearings/h1/2026-12-01/submission/versions,       unstructured-drafts.submit-version",
        "GET,    /hearings/h1/2026-12-01/submission/versions,       unstructured-drafts.get-versions",
        "GET,    /hearings/h1/2026-12-01/submission/versions/2,     unstructured-drafts.get-version",
        "GET,    /hearings/h1/2026-12-01/send-status,               unstructured-drafts.get-hearing-send-status",
        "GET,    /send-status,                                      unstructured-drafts.get-court-list-send-status"})
    void production_filter_should_give_each_contract_operation_its_lld_action(final String method,
                                                                               final String path,
                                                                               final String action)
            throws Exception {
        final MockHttpServletRequest request = request(method, path);
        request.addHeader(ACTION, "caller.chosen-action");

        final HttpServletRequest seen = pass(production(), request);

        assertThat(Collections.list(seen.getHeaders(ACTION))).containsExactly(action);
    }

    @ParameterizedTest
    @CsvSource({
        "POST,   /hearings/h1/2026-12-01/submission",
        "GET,    /hearings/h1/2026-12-01/submission/draft",
        "GET,    /hearings/h1/submission",
        "GET,    /hearings/h1/2026-12-01/submission/versions/2/extra",
        "DELETE, /submissions/s1"})
    void production_filter_should_give_no_action_to_a_method_and_path_outside_the_contract(final String method,
                                                                                         final String path)
            throws Exception {
        final MockHttpServletRequest request = request(method, path);
        request.addHeader(ACTION, "unstructured-drafts.get-submission");

        final HttpServletRequest seen = pass(production(), request);

        assertThat(seen.getHeader(ACTION)).isNull();
        assertThat(Collections.list(seen.getHeaderNames())).doesNotContain(ACTION);
    }

    @ParameterizedTest
    @CsvSource({
        "GET,  /things,               unstructureddrafts.read-things",
        "HEAD, /things,               unstructureddrafts.read-things",
        "PUT,  /things/1,             unstructureddrafts.write-thing",
        "GET,  /things;x=y,           unstructureddrafts.read-things",
        "GET,  /%74hings,             unstructureddrafts.read-things",
        "PUT,  /things/1;jsessionid=1, unstructureddrafts.write-thing"})
    void each_mapped_method_and_path_should_get_its_action(final String method, final String path,
                                                           final String action) throws Exception {
        final HttpServletRequest seen = pass(request(method, path));

        assertThat(seen.getHeader(ACTION)).isEqualTo(action);
        assertThat(Collections.list(seen.getHeaders("cpp-action"))).containsExactly(action);
        assertThat(Collections.list(seen.getHeaderNames())).containsOnlyOnce(ACTION);
    }

    @Test
    void a_route_should_not_change_when_its_methods_do() {
        final Set<String> methods = new HashSet<>(Set.of("GET"));
        final ActionRoute route = new ActionRoute(methods, Pattern.compile("/x"), "a");
        methods.add("POST");

        assertThat(route.matches("POST", "/x")).isFalse();
        assertThat(route.matches("GET", "/x")).isTrue();
    }

    @Test
    void a_known_request_should_get_its_action_even_when_the_caller_sent_another() throws Exception {
        final MockHttpServletRequest request = request("GET", "/things");
        request.addHeader(ACTION, "something.else");

        final HttpServletRequest seen = pass(request);

        assertThat(seen.getHeader(ACTION)).isEqualTo(READ_THINGS);
        assertThat(Collections.list(seen.getHeaders("cpp-action"))).containsExactly(READ_THINGS);
        assertThat(Collections.list(seen.getHeaderNames())).containsOnlyOnce(ACTION);
        assertThat(seen.getHeader("Other")).isNull();
        assertThat(Collections.list(seen.getHeaders("Other"))).isEmpty();
    }

    @Test
    void the_path_should_be_read_without_a_context_path_when_there_is_none() throws Exception {
        final HttpServletRequest seen = pass(new MockHttpServletRequest("GET", "/things"));

        assertThat(seen.getHeader(ACTION)).isEqualTo(READ_THINGS);
    }

    @ParameterizedTest
    @CsvSource({
        "POST,   /things",
        "PUT,    /things",
        "DELETE, /things",
        "GET,    /things/1",
        "DELETE, /things/1",
        "PUT,    /things/1/extra",
        "get,    /things",
        "GET,    /",
        "GET,    /unknown"})
    void other_methods_and_paths_should_get_no_action_and_lose_the_callers(final String method, final String path)
            throws Exception {
        final MockHttpServletRequest request = request(method, path);
        request.addHeader(ACTION, READ_THINGS);
        request.addHeader("Other", "kept");

        final HttpServletRequest seen = pass(request);

        assertThat(seen.getHeader(ACTION)).isNull();
        assertThat(seen.getHeader("cpp-action")).isNull();
        assertThat(Collections.list(seen.getHeaders(ACTION))).isEmpty();
        assertThat(Collections.list(seen.getHeaderNames())).doesNotContain(ACTION).contains("Other");
        assertThat(seen.getHeader("Other")).isEqualTo("kept");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "application/vnd.unstructureddrafts.read-things+json",
        "APPLICATION/VND.unstructureddrafts.read-things+JSON",
        "application/vnd.unstructureddrafts.write-thing+json; charset=UTF-8",
        "  application/vnd.x  ",
        "Application/Vnd.anything"})
    void a_vendor_content_type_should_be_refused_with_415_before_the_chain(final String contentType)
            throws Exception {
        final MockHttpServletRequest request = request("GET", "/things");
        request.addHeader("Content-Type", contentType);

        assertThat(pass(request)).isNull();
        assertThat(response.getStatus()).isEqualTo(415);
    }

    @Test
    void a_vendor_media_type_in_a_second_content_type_header_should_be_refused_with_415() throws Exception {
        final MockHttpServletRequest request = request("GET", "/things");
        request.addHeader("Content-Type", "application/json");
        request.addHeader("Content-Type", "application/vnd.unstructureddrafts.read-things+json");

        assertThat(pass(request)).isNull();
        assertThat(response.getStatus()).isEqualTo(415);
    }

    @Test
    void a_vendor_content_type_set_only_as_the_content_type_should_be_refused_with_415() throws Exception {
        final MockHttpServletRequest request = new MockHttpServletRequest("PUT", "/things/1") {
            @Override
            public String getContentType() {
                return "application/vnd.unstructureddrafts.write-thing+json";
            }
        };

        assertThat(pass(request)).isNull();
        assertThat(response.getStatus()).isEqualTo(415);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "application/vnd.unstructureddrafts.read-things+json",
        "application/json, application/vnd.unstructureddrafts.read-things+json",
        "application/json,application/VND.unstructureddrafts.read-things+json;q=0.9",
        "APPLICATION/VND.UNSTRUCTUREDDRAFTS.READ-THINGS+JSON",
        "*/*;q=0.1, text/plain , application/vnd.x+json; charset=utf-8"})
    void a_vendor_accept_should_be_refused_with_406_before_the_chain(final String accept) throws Exception {
        final MockHttpServletRequest request = request("GET", "/things");
        request.addHeader("Accept", accept);

        assertThat(pass(request)).isNull();
        assertThat(response.getStatus()).isEqualTo(406);
    }

    @Test
    void a_vendor_media_type_in_a_second_accept_header_should_be_refused_with_406() throws Exception {
        final MockHttpServletRequest request = request("GET", "/things");
        request.addHeader("Accept", "application/json");
        request.addHeader("Accept", "application/vnd.unstructureddrafts.read-things+json");

        assertThat(pass(request)).isNull();
        assertThat(response.getStatus()).isEqualTo(406);
    }

    @Test
    void a_vendor_content_type_should_win_over_a_vendor_accept() throws Exception {
        final MockHttpServletRequest request = request("GET", "/things");
        request.addHeader("Content-Type", "application/vnd.a+json");
        request.addHeader("Accept", "application/vnd.b+json");

        assertThat(pass(request)).isNull();
        assertThat(response.getStatus()).isEqualTo(415);
    }

    @ParameterizedTest
    @ValueSource(strings = {"application/json", "*/*", "application/problem+json",
        "application/json, application/problem+json;q=0.9, */*;q=0.1"})
    void plain_media_types_should_pass(final String mediaType) throws Exception {
        final MockHttpServletRequest request = request("GET", "/things");
        request.addHeader("Accept", mediaType);
        request.addHeader("Content-Type", mediaType);

        final HttpServletRequest seen = pass(request);

        assertThat(seen).isNotNull();
        assertThat(seen.getHeader(ACTION)).isEqualTo(READ_THINGS);
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/actuator/health", "/actuator", "/error"})
    void excluded_paths_should_pass_unchanged_and_unguarded(final String path) throws Exception {
        final MockHttpServletRequest request = request("GET", path);
        request.addHeader("Content-Type", "application/vnd.unstructureddrafts.read-things+json");
        request.addHeader("Accept", "application/vnd.unstructureddrafts.read-things+json");

        assertThat(pass(request)).isSameAs(request);
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void options_should_pass_unchanged_and_unguarded() throws Exception {
        final MockHttpServletRequest request = request("OPTIONS", "/things");
        request.addHeader("Content-Type", "application/vnd.unstructureddrafts.read-things+json");
        request.addHeader("Accept", "application/vnd.unstructureddrafts.read-things+json");

        assertThat(pass(request)).isSameAs(request);
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void the_action_header_should_be_the_one_the_authorisation_filter_reads() throws Exception {
        final HttpAuthzProperties properties = properties(List.of("/actuator", "/error"));
        properties.setActionHeader("X-Action");
        final ActionHeaderFilter configured = new ActionHeaderFilter(properties, ROUTES);
        final MockHttpServletRequest known = request("GET", "/things");
        known.addHeader("x-action", "something.else");
        final MockHttpServletRequest unknown = request("POST", "/things");
        unknown.addHeader("X-Action", READ_THINGS);

        final HttpServletRequest seenKnown = pass(configured, known);
        final HttpServletRequest seenUnknown = pass(configured, unknown);

        assertThat(seenKnown.getHeader("X-Action")).isEqualTo(READ_THINGS);
        assertThat(Collections.list(seenKnown.getHeaders("x-action"))).containsExactly(READ_THINGS);
        assertThat(Collections.list(seenKnown.getHeaderNames())).containsOnlyOnce("X-Action");
        assertThat(seenKnown.getHeader(ACTION)).isNull();
        assertThat(seenUnknown.getHeader("X-Action")).isNull();
        assertThat(Collections.list(seenUnknown.getHeaderNames())).doesNotContain("X-Action");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t"})
    void a_null_or_blank_action_header_setting_should_stop_start_up(final String header) {
        final HttpAuthzProperties properties = properties(List.of());
        properties.setActionHeader(header);

        assertThatThrownBy(() -> new ActionHeaderFilter(properties, ROUTES))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("authz.http.action-header");
    }

    @Test
    void the_default_properties_should_use_cpp_action() throws Exception {
        assertThat(pass(new ActionHeaderFilter(new HttpAuthzProperties(), ROUTES), request("GET", "/things"))
                .getHeader(ACTION)).isEqualTo(READ_THINGS);
    }

    @Test
    void excluded_paths_should_come_from_the_authorisation_properties() throws Exception {
        final HttpAuthzProperties properties = properties(List.of("/things"));
        final StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("authz", properties);
        final ActionHeaderFilter configured = new ActionHeaderFilter(beans.getBeanProvider(HttpAuthzProperties.class));
        final MockHttpServletRequest request = request("GET", "/things");
        request.addHeader("Accept", "application/vnd.x+json");

        assertThat(pass(configured, request)).isSameAs(request);
    }

    @Test
    void excluded_paths_should_default_to_the_authorisation_filters_defaults_when_it_is_disabled()
            throws Exception {
        final ActionHeaderFilter unconfigured = new ActionHeaderFilter(
                new StaticListableBeanFactory().getBeanProvider(HttpAuthzProperties.class));
        final MockHttpServletRequest health = request("GET", "/actuator/health");
        health.addHeader("Accept", "application/vnd.x+json");

        assertThat(pass(unconfigured, health)).isSameAs(health);

        final MockHttpServletRequest things = request("GET", "/things");
        things.addHeader("Accept", "application/vnd.x+json");
        assertThat(pass(unconfigured, things)).isNull();
        assertThat(response.getStatus()).isEqualTo(406);
    }
}
