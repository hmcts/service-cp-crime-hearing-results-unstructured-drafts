package uk.gov.hmcts.cp.unstructureddrafts.filters;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;
import uk.gov.moj.cpp.authz.http.config.HttpAuthzProperties;

/**
 * Sets the action header (CPP-ACTION, or whatever {@code authz.http.action-header} names) from the
 * request method and path, and refuses vendor media types, for the Drools authorisation filter of
 * {@code cp-auth-rules-filter}.
 *
 * <p>That filter's {@code RequestActionResolver} names the action from, in order: (1) an
 * {@code application/vnd.*} token in Content-Type, (2) the first such token in Accept, (3) the
 * action header, (4) {@code "<METHOD> <path>"}. This filter makes sure only (3) or (4) can apply,
 * and that (3) is always the service's own choice:</p>
 * <ul>
 *   <li><b>Method-aware actions.</b> The action comes from the method and the path within the
 *   application together, as {@link ActionRoute#ROUTES} names them, never from the caller: an
 *   action header the caller sent is replaced, or removed when the method and path have no action.
 *   A request with no action is then named {@code "<METHOD> <path>"} by the authorisation filter,
 *   which no rule admits, so it is refused with 403.</li>
 *   <li><b>No vendor media types.</b> Because the resolver ranks a vendor media type above the
 *   action header, a caller could otherwise choose the action. The service consumes and produces
 *   only plain JSON, so a request with {@code application/vnd.} (any case) in its Content-Type is
 *   refused with 415, and one with it in any part of any Accept header with 406, before
 *   authorisation runs.</li>
 * </ul>
 *
 * <p>OPTIONS requests and paths under the authorisation filter's
 * {@code authz.http.exclude-path-prefixes} are passed through unchanged, as that filter does not
 * authorise them. Paths are read as that filter reads them
 * ({@link UrlPathHelper#getPathWithinApplication}, without the context path, path parameters
 * removed and percent-encoding decoded).</p>
 *
 * <p>Both behaviours stay active when the authorisation filter is disabled
 * ({@code authz.http.enabled=false}); the excluded prefixes and the header name then take that
 * filter's defaults.</p>
 *
 * <p>A null or blank {@code authz.http.action-header} stops the application at start-up: the
 * authorisation filter would then read no action header at all, so every request would be named
 * {@code "<METHOD> <path>"} and refused.</p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ActionHeaderFilter extends OncePerRequestFilter {

    private static final String CONTENT_TYPE = "Content-Type";
    private static final String ACCEPT = "Accept";
    private static final String OPTIONS = "OPTIONS";

    /**
     * The literal every vendor token of the resolver starts with, matched case-insensitively as the
     * resolver does, so this refuses at least every value the resolver would read an action from.
     */
    private static final Pattern VENDOR_MEDIA_TYPE = Pattern.compile("(?i)application/vnd\\.");

    private final UrlPathHelper urlPathHelper = new UrlPathHelper();
    private final List<String> excludePathPrefixes;
    private final String actionHeader;
    private final List<ActionRoute> routes;

    /**
     * Uses the service's route table and the authorisation filter's properties, or their defaults
     * when that filter is disabled.
     *
     * @param authzProperties the authorisation filter's properties
     */
    @Autowired
    public ActionHeaderFilter(final ObjectProvider<HttpAuthzProperties> authzProperties) {
        this(authzProperties.getIfAvailable(HttpAuthzProperties::new), ActionRoute.ROUTES);
    }

    /**
     * Takes the excluded path prefixes and the action header's name from the given properties.
     *
     * @param authzProperties the authorisation filter's properties
     * @param routes          the actions the service names, first match wins
     * @throws IllegalStateException when the action header's name is null or blank
     */
    public ActionHeaderFilter(final HttpAuthzProperties authzProperties, final List<ActionRoute> routes) {
        super();
        this.excludePathPrefixes = List.copyOf(authzProperties.getExcludePathPrefixes());
        final String header = authzProperties.getActionHeader();
        if (header == null || header.isBlank()) {
            throw new IllegalStateException("authz.http.action-header must name the action header (for example"
                    + " CPP-ACTION); it is null or blank, so the authorisation filter would read no action");
        }
        this.actionHeader = header;
        this.routes = List.copyOf(routes);
    }

    @Override
    protected void doFilterInternal(final HttpServletRequest request, final HttpServletResponse response,
                                    final FilterChain filterChain) throws ServletException, IOException {
        final String path = urlPathHelper.getPathWithinApplication(request);
        if (OPTIONS.equalsIgnoreCase(request.getMethod()) || isExcluded(path)) {
            filterChain.doFilter(request, response);
        } else if (hasVendorMediaType(request, CONTENT_TYPE) || hasVendorMediaType(request.getContentType())) {
            response.sendError(HttpServletResponse.SC_UNSUPPORTED_MEDIA_TYPE);
        } else if (hasVendorMediaType(request, ACCEPT)) {
            response.sendError(HttpServletResponse.SC_NOT_ACCEPTABLE);
        } else {
            filterChain.doFilter(
                    new ActionHeaderRequestWrapper(request, actionHeader, actionFor(request.getMethod(), path)),
                    response);
        }
    }

    private boolean isExcluded(final String path) {
        return excludePathPrefixes.stream().anyMatch(path::startsWith);
    }

    private static boolean hasVendorMediaType(final HttpServletRequest request, final String header) {
        final Enumeration<String> values = request.getHeaders(header);
        return values != null && Collections.list(values).stream().anyMatch(ActionHeaderFilter::hasVendorMediaType);
    }

    private static boolean hasVendorMediaType(final String value) {
        return value != null && VENDOR_MEDIA_TYPE.matcher(value).find();
    }

    private String actionFor(final String method, final String path) {
        return routes.stream()
                .filter(route -> route.matches(method, path))
                .map(ActionRoute::action)
                .findFirst()
                .orElse(null);
    }

    /** Presents the service's action, or no action at all, as the action header. */
    private static final class ActionHeaderRequestWrapper extends HttpServletRequestWrapper {

        private final String header;
        private final String action;

        /* default */ ActionHeaderRequestWrapper(final HttpServletRequest request, final String header,
                                                 final String action) {
            super(request);
            this.header = header;
            this.action = action;
        }

        @Override
        public String getHeader(final String name) {
            return header.equalsIgnoreCase(name) ? action : super.getHeader(name);
        }

        @Override
        public Enumeration<String> getHeaders(final String name) {
            final Enumeration<String> values;
            if (header.equalsIgnoreCase(name)) {
                values = action == null ? Collections.emptyEnumeration() : Collections.enumeration(List.of(action));
            } else {
                values = super.getHeaders(name);
            }
            return values;
        }

        @Override
        public Enumeration<String> getHeaderNames() {
            final List<String> names = Collections.list(super.getHeaderNames());
            names.removeIf(header::equalsIgnoreCase);
            if (action != null) {
                names.add(header);
            }
            return Collections.enumeration(names);
        }
    }
}
