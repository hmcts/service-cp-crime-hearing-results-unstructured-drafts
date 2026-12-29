package uk.gov.hmcts.cp.unstructureddrafts.http;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import lombok.extern.slf4j.Slf4j;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.io.CloseMode;
import org.apache.hc.core5.util.TimeValue;
import org.apache.hc.core5.util.Timeout;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import uk.gov.hmcts.cp.unstructureddrafts.clients.common.CQRSClientProperties;

/**
 * The outbound HTTP stack, as CDKS: Apache HttpClient 5 with a connection pool, and a
 * {@link RestClientFactory} that builds each {@code RestClient} with its own timeouts.
 *
 * <p>Automatic retries are off: hearing is called while the user waits and is never retried
 * (ADR-011). CDKS's optional payload debug logging is left out (NFR-001).</p>
 *
 * <p>Unlike CDKS, each client gets its own pool (PR #16 review): the connect timeout is a setting of
 * the pool, so a shared pool would let the last client built set it for every client. The factory
 * is a bean and closes the clients it built when the application stops.</p>
 */
@Configuration
public class RestClientFactoryConfig {

    /**
     * The factory the clients' {@code RestClient}s are built with, its pool sized by
     * {@code cqrs.client.pool}; Spring closes it on shutdown.
     *
     * @param properties the gateway settings
     * @return the factory
     */
    @Bean
    public RestClientFactory restClientFactory(final CQRSClientProperties properties) {
        final CQRSClientProperties.Pool pool = properties.pool();
        return new RestClientFactory(pool.maxTotal(), pool.maxPerRoute(), pool.idleEviction());
    }

    /**
     * Builds a {@code RestClient} for one base URL with its timeouts, each on its own pool, and
     * closes them all when closed.
     */
    @Slf4j
    public static class RestClientFactory implements AutoCloseable {

        private final int maxTotal;
        private final int maxPerRoute;
        private final TimeValue idleEviction;
        private final List<CloseableHttpClient> httpClients = new CopyOnWriteArrayList<>();

        /**
         * A factory whose clients each get a pool of this size.
         *
         * @param maxTotal the most connections in a client's pool
         * @param maxPerRoute the most connections to one host
         * @param idleEviction how long a connection may stay idle before it is closed
         */
        public RestClientFactory(final int maxTotal, final int maxPerRoute, final Duration idleEviction) {
            this.maxTotal = maxTotal;
            this.maxPerRoute = maxPerRoute;
            this.idleEviction = TimeValue.of(idleEviction);
        }

        /**
         * Builds a client.
         *
         * @param baseUrl the base URL
         * @param defaultHeaders headers sent on every call, or {@code null}
         * @param connectTimeout the connect timeout
         * @param readTimeout the read (response) timeout
         * @return the client
         */
        public RestClient build(final String baseUrl,
                                final Map<String, String> defaultHeaders,
                                final Duration connectTimeout,
                                final Duration readTimeout) {
            final RequestConfig requestConfig = RequestConfig.custom()
                    .setConnectionRequestTimeout(Timeout.of(connectTimeout))
                    .setResponseTimeout(Timeout.of(readTimeout))
                    .build();

            @SuppressWarnings("PMD.CloseResource") // closed by close(), when the context stops
            final CloseableHttpClient httpClient = HttpClients.custom()
                    .setConnectionManager(PoolingHttpClientConnectionManagerBuilder.create()
                            .setMaxConnTotal(maxTotal)
                            .setMaxConnPerRoute(maxPerRoute)
                            .setDefaultConnectionConfig(ConnectionConfig.custom()
                                    .setConnectTimeout(Timeout.of(connectTimeout))
                                    .build())
                            .build())
                    .setDefaultRequestConfig(requestConfig)
                    .evictExpiredConnections()
                    .evictIdleConnections(idleEviction)
                    .disableAutomaticRetries()
                    .build();
            httpClients.add(httpClient);

            final RestClient.Builder builder = RestClient.builder()
                    .baseUrl(baseUrl)
                    .requestFactory(new HttpComponentsClientHttpRequestFactory(httpClient))
                    .requestInterceptor(new CorrelationIdInterceptor());
            if (defaultHeaders != null) {
                defaultHeaders.forEach(builder::defaultHeader);
            }
            builder.defaultHeader("Accept-Encoding", "gzip");
            return builder.build();
        }

        /**
         * Closes every client built, with its pool and eviction thread.
         */
        @Override
        public void close() {
            httpClients.forEach(httpClient -> httpClient.close(CloseMode.GRACEFUL));
            log.debug("Closed {} HTTP client(s)", httpClients.size());
            httpClients.clear();
        }
    }
}
