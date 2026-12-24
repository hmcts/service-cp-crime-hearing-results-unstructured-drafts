package uk.gov.hmcts.cp.unstructureddrafts.http;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.regex.Pattern;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Copies the inbound {@code CPPCLIENTCORRELATIONID} to every outbound {@code RestClient} call, as
 * CDKS's interceptor does; attached to every client by {@code RestClientFactoryConfig}.
 *
 * <p>Only a value the caller sent is copied, and only when it is safe to put in a header (the
 * pattern CDKS's {@code CorrelationIds.sanitise} uses); none is generated here and the MDC is not
 * touched.</p>
 */
public class CorrelationIdInterceptor implements ClientHttpRequestInterceptor {

    /** The correlation header of the CP context APIs, also this service's contract header. */
    public static final String HEADER = "CPPCLIENTCORRELATIONID";

    private static final Pattern SAFE = Pattern.compile("[A-Za-z0-9._:-]{1,64}");

    @Override
    public ClientHttpResponse intercept(final HttpRequest request, final byte[] body,
                                        final ClientHttpRequestExecution execution) throws IOException {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            final HttpServletRequest inbound = attributes.getRequest();
            final String correlationId = inbound.getHeader(HEADER);
            if (correlationId != null && SAFE.matcher(correlationId).matches()) {
                request.getHeaders().set(HEADER, correlationId);
            }
        }
        return execution.execute(request, body);
    }
}
