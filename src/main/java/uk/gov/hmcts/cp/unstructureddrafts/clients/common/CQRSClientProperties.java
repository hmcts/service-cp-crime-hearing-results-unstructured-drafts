package uk.gov.hmcts.cp.unstructureddrafts.clients.common;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * The CP context APIs behind the gateway ({@code cqrs.client}, as CDKS): base URL, timeouts and
 * the user ID header name.
 *
 * @param baseUrl the gateway base URL
 * @param connectTimeoutMs the connect timeout in milliseconds
 * @param readTimeoutMs the read timeout in milliseconds
 * @param headers the header names
 */
@Validated
@ConfigurationProperties(prefix = "cqrs.client")
public record CQRSClientProperties(
        @NotBlank String baseUrl,
        @Positive int connectTimeoutMs,
        @Positive int readTimeoutMs,
        Headers headers) {

    private static final int DEFAULT_CONNECT_TIMEOUT_MS = 2000;
    private static final int DEFAULT_READ_TIMEOUT_MS = 5000;

    /**
     * Applies the defaults for unset values.
     */
    public CQRSClientProperties {
        if (connectTimeoutMs <= 0) {
            connectTimeoutMs = DEFAULT_CONNECT_TIMEOUT_MS;
        }
        if (readTimeoutMs <= 0) {
            readTimeoutMs = DEFAULT_READ_TIMEOUT_MS;
        }
        if (headers == null) {
            headers = new Headers(null);
        }
    }

    /**
     * The connect timeout.
     *
     * @return the connect timeout
     */
    public Duration connectTimeout() {
        return Duration.ofMillis(connectTimeoutMs);
    }

    /**
     * The read timeout.
     *
     * @return the read timeout
     */
    public Duration readTimeout() {
        return Duration.ofMillis(readTimeoutMs);
    }

    /**
     * Header names.
     *
     * @param cjsCppuid the user ID header, {@code CJSCPPUID} by default
     */
    public record Headers(String cjsCppuid) {

        /**
         * Applies the default header name.
         */
        public Headers {
            if (cjsCppuid == null || cjsCppuid.isBlank()) {
                cjsCppuid = "CJSCPPUID";
            }
        }
    }
}
