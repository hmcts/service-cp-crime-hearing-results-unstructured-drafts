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

    /**
     * The service's route table. Empty until the first endpoint lands: every business request then
     * has no action, is named {@code "<METHOD> <path>"} by the authorisation filter, matches no rule
     * and is refused with 403.
     */
    public static final List<ActionRoute> ROUTES = List.of();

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
}
