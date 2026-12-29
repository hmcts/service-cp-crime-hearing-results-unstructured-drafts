package uk.gov.hmcts.cp.unstructureddrafts.clients.common;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * The CP context APIs behind the gateway ({@code cqrs.client}, as CDKS): base URL, timeouts,
 * the connection pool and the user ID header name.
 *
 * @param baseUrl the gateway base URL
 * @param connectTimeoutMs the connect timeout in milliseconds
 * @param readTimeoutMs the read timeout in milliseconds
 * @param headers the header names
 * @param pool the connection pool of each client
 */
@Validated
@ConfigurationProperties(prefix = "cqrs.client")
public record CQRSClientProperties(
        @NotBlank String baseUrl,
        @Positive int connectTimeoutMs,
        @Positive int readTimeoutMs,
        Headers headers,
        Pool pool) {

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
        if (pool == null) {
            pool = new Pool(0, 0, 0);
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

    /**
     * The connection pool each client gets ({@code cqrs.client.pool}); an unset or non-positive
     * value takes its default.
     *
     * @param maxTotal the most connections in the pool, 200 by default
     * @param maxPerRoute the most connections to one host, 50 by default
     * @param idleEvictionMs how long a connection may stay idle before it is closed, in
     *     milliseconds, 3 minutes by default
     */
    public record Pool(int maxTotal, int maxPerRoute, long idleEvictionMs) {

        private static final int DEFAULT_MAX_TOTAL = 200;
        private static final int DEFAULT_MAX_PER_ROUTE = 50;
        private static final long DEFAULT_IDLE_EVICTION_MS = Duration.ofMinutes(3).toMillis();

        /**
         * Applies the defaults for unset values.
         */
        public Pool {
            if (maxTotal <= 0) {
                maxTotal = DEFAULT_MAX_TOTAL;
            }
            if (maxPerRoute <= 0) {
                maxPerRoute = DEFAULT_MAX_PER_ROUTE;
            }
            if (idleEvictionMs <= 0) {
                idleEvictionMs = DEFAULT_IDLE_EVICTION_MS;
            }
        }

        /**
         * How long a connection may stay idle.
         *
         * @return the idle eviction time
         */
        public Duration idleEviction() {
            return Duration.ofMillis(idleEvictionMs);
        }
    }
}
