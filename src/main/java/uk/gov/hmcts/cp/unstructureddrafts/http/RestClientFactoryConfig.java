package uk.gov.hmcts.cp.unstructureddrafts.http;

import java.time.Duration;
import java.util.Map;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.util.TimeValue;
import org.apache.hc.core5.util.Timeout;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * The outbound HTTP stack, as CDKS: one pooled Apache HttpClient 5 connection manager, and a
 * {@link RestClientFactory} that builds each {@code RestClient} with its own timeouts.
 *
 * <p>Automatic retries are off: hearing is called while the user waits and is never retried
 * (ADR-011). CDKS's optional payload debug logging is left out (NFR-001).</p>
 */
@Configuration
public class RestClientFactoryConfig {

    private static final int MAX_CONNECTIONS = 200;
    private static final int MAX_CONNECTIONS_PER_ROUTE = 50;
    private static final TimeValue IDLE_EVICTION = TimeValue.ofMinutes(3);

    /**
     * The shared connection pool.
     *
     * @return the pool
     */
    @Bean(destroyMethod = "close")
    public PoolingHttpClientConnectionManager httpClientConnectionManager() {
        return PoolingHttpClientConnectionManagerBuilder.create()
                .setMaxConnTotal(MAX_CONNECTIONS)
                .setMaxConnPerRoute(MAX_CONNECTIONS_PER_ROUTE)
                .build();
    }

    /**
     * The factory the clients' {@code RestClient}s are built with.
     *
     * @param connectionManager the shared pool
     * @return the factory
     */
    @Bean
    public RestClientFactory restClientFactory(final PoolingHttpClientConnectionManager connectionManager) {
        return new RestClientFactory(connectionManager);
    }

    /**
     * Builds a {@code RestClient} for one base URL with its timeouts.
     */
    public static class RestClientFactory {

        private final PoolingHttpClientConnectionManager connectionManager;

        /**
         * Creates the factory.
         *
         * @param connectionManager the shared pool
         */
        public RestClientFactory(final PoolingHttpClientConnectionManager connectionManager) {
            this.connectionManager = connectionManager;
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
            connectionManager.setDefaultConnectionConfig(ConnectionConfig.custom()
                    .setConnectTimeout(Timeout.of(connectTimeout))
                    .build());

            final RequestConfig requestConfig = RequestConfig.custom()
                    .setConnectionRequestTimeout(Timeout.of(connectTimeout))
                    .setResponseTimeout(Timeout.of(readTimeout))
                    .build();

            @SuppressWarnings("PMD.CloseResource") // closed with the request factory when the context stops
            final CloseableHttpClient httpClient = HttpClients.custom()
                    .setConnectionManager(connectionManager)
                    .setConnectionManagerShared(true)
                    .setDefaultRequestConfig(requestConfig)
                    .evictExpiredConnections()
                    .evictIdleConnections(IDLE_EVICTION)
                    .disableAutomaticRetries()
                    .build();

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
    }
}
