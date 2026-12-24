package uk.gov.hmcts.cp.unstructureddrafts.clients.config;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;
import uk.gov.hmcts.cp.unstructureddrafts.clients.common.CQRSClientProperties;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.HearingClient;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.HearingClientConfig;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.HearingClientImpl;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.mapper.HearingDtoMapper;
import uk.gov.hmcts.cp.unstructureddrafts.http.RestClientFactoryConfig.RestClientFactory;

/**
 * The CP context API clients, as CDKS's {@code CdkClientsConfig} and {@code ExternalClientsConfig}:
 * the {@code cqrsRestClient} for the gateway, and each client registered once here (not also as a
 * {@code @Component}).
 */
@Configuration
@EnableConfigurationProperties({CQRSClientProperties.class, HearingClientConfig.class})
public class ClientsConfig {

    /**
     * The gateway client.
     *
     * @param factory builds the client
     * @param properties the gateway settings
     * @return the client
     */
    @Bean
    public RestClient cqrsRestClient(final RestClientFactory factory, final CQRSClientProperties properties) {
        return factory.build(properties.baseUrl(), null, properties.connectTimeout(), properties.readTimeout());
    }

    /**
     * The hearing client.
     *
     * @param restClient the gateway client
     * @param cqrsClientProperties the gateway settings
     * @param hearingProps the hearing settings
     * @param mapper builds the snapshot
     * @return the client
     */
    @Bean
    public HearingClient hearingClient(@Qualifier("cqrsRestClient") final RestClient restClient,
                                       final CQRSClientProperties cqrsClientProperties,
                                       final HearingClientConfig hearingProps,
                                       final HearingDtoMapper mapper) {
        return new HearingClientImpl(restClient, cqrsClientProperties, hearingProps, mapper);
    }
}
