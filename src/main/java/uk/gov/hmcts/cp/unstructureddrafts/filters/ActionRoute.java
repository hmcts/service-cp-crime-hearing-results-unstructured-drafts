package uk.gov.hmcts.cp.unstructureddrafts.filters;

import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * An authorisation action, named for one or more HTTP methods on the paths a pattern matches whole.
 *
 * <p>The action names here are the ones the Drools rules under {@code src/main/resources/acl}
 * admit. Each endpoint the service serves gets its route in {@link #ROUTES} and a rule in the ACL,
 * together, in the change that adds the endpoint.</p>
 *
 * @param methods the HTTP methods, upper case
 * @param path    the pattern the whole path within the application must match
 * @param action  the action name the rules see
 */
public record ActionRoute(Set<String> methods, Pattern path, String action) {

    private static final String GET = "GET";

    /** One path segment: a path parameter's value. */
    private static final String SEGMENT = "[^/]+";

    /** {@code /hearings/{hearingId}/{hearingDay}}. */
    private static final String HEARING_DAY = "/hearings/" + SEGMENT + "/" + SEGMENT;

    /**
     * The service's route table: one route per operation of the API contract, with the LLD's action
     * name (sections 3.2 and 4.9; see {@code docs/api-contract.md}). A business request matching no
     * route has no action, is named {@code "<METHOD> <path>"} by the authorisation filter, matches
     * no rule and is refused with 403.
     */
    public static final List<ActionRoute> ROUTES = List.of(
            route(GET, HEARING_DAY + "/submission", "unstructured-drafts.get-submission"),
            route("PUT", HEARING_DAY + "/submission/draft", "unstructured-drafts.save-draft"),
            route("DELETE", HEARING_DAY + "/submission/draft/changes", "unstructured-drafts.discard-draft-changes"),
            route(GET, "/submissions/" + SEGMENT, "unstructured-drafts.get-submission-by-id"),
            route("POST", HEARING_DAY + "/submission/versions", "unstructured-drafts.submit-version"),
            route(GET, HEARING_DAY + "/submission/versions", "unstructured-drafts.get-versions"),
            route(GET, HEARING_DAY + "/submission/versions/" + SEGMENT, "unstructured-drafts.get-version"),
            route(GET, HEARING_DAY + "/send-status", "unstructured-drafts.get-hearing-send-status"),
            route(GET, "/send-status", "unstructured-drafts.get-court-list-send-status"));

    /**
     * Copies the methods so the route cannot change after it is built.
     *
     * @param methods the HTTP methods, upper case
     * @param path    the pattern the whole path within the application must match
     * @param action  the action name the rules see
     */
    public ActionRoute {
        methods = Set.copyOf(methods);
    }

    /**
     * Whether this route names the given request.
     *
     * @param requestMethod the request's method
     * @param requestPath   the request's path within the application
     * @return true when the method is one of this route's and the whole path matches
     */
    public boolean matches(final String requestMethod, final String requestPath) {
        return methods.contains(requestMethod) && path.matcher(requestPath).matches();
    }

    private static ActionRoute route(final String method, final String path, final String action) {
        return new ActionRoute(Set.of(method), Pattern.compile(path), action);
    }
}
