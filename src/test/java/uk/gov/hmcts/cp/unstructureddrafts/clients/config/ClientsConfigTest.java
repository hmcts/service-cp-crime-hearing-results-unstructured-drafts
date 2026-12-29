package uk.gov.hmcts.cp.unstructureddrafts.clients.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.web.client.RestClient;
import uk.gov.hmcts.cp.unstructureddrafts.clients.common.CQRSClientProperties;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.HearingClient;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.mapper.HearingDtoMapper;
import uk.gov.hmcts.cp.unstructureddrafts.http.RestClientFactoryConfig;
import uk.gov.hmcts.cp.unstructureddrafts.http.RestClientFactoryConfig.RestClientFactory;

class ClientsConfigTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
            .withUserConfiguration(RestClientFactoryConfig.class, ClientsConfig.class, HearingDtoMapper.class)
            .withPropertyValues("cqrs.client.base-url=http://localhost:8080");

    private static final String[] HEARING_SETTINGS = {
        "cqrs.client.hearing.get-hearing-accept-header=application/vnd.hearing.get.hearing+json",
        "cqrs.client.hearing.get-hearing-path=/hearing-query-api/query/api/rest/hearing/hearings/{hearingId}",
    };

    @Test
    void start_withHearingSettings_should_createTheHearingClient() {
        runner.withPropertyValues(HEARING_SETTINGS)
                .run(context -> assertThat(context).hasSingleBean(HearingClient.class));
    }

    @Test
    void start_withPoolSettings_should_bindThem() {
        runner.withPropertyValues(HEARING_SETTINGS)
                .withPropertyValues(
                        "cqrs.client.pool.max-total=20",
                        "cqrs.client.pool.max-per-route=10",
                        "cqrs.client.pool.idle-eviction-ms=60000")
                .run(context -> assertThat(context.getBean(CQRSClientProperties.class).pool())
                        .isEqualTo(new CQRSClientProperties.Pool(20, 10, 60_000)));
    }

    @Test
    void start_withoutPoolSettings_should_useTheDefaults() {
        runner.withPropertyValues(HEARING_SETTINGS)
                .run(context -> {
                    final CQRSClientProperties.Pool pool = context.getBean(CQRSClientProperties.class).pool();
                    assertThat(pool.maxTotal()).isEqualTo(200);
                    assertThat(pool.maxPerRoute()).isEqualTo(50);
                    assertThat(pool.idleEviction()).isEqualTo(Duration.ofMinutes(3));
                });
    }

    @Test
    void start_withoutHearingSettings_should_failNamingTheMissingProperty() {
        runner.run(context -> assertThat(context).hasFailed()
                .getFailure().rootCause().hasMessageContaining("getHearingAcceptHeader")
                .hasMessageContaining("getHearingPath"));
    }

    @Test
    @SuppressWarnings("PMD.CloseResource") // closing it is what the test does
    void close_factory_should_closeTheClientsItBuilt() {
        final RestClientFactory factory = new RestClientFactory(10, 5, Duration.ofMinutes(1));
        final RestClient restClient = factory.build("http://localhost:1", Map.of("X-Synthetic", "1"),
                Duration.ofMillis(200), Duration.ofMillis(200));

        factory.close();

        assertThatThrownBy(() -> restClient.get().uri("/").retrieve().toBodilessEntity())
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("shut down");
    }
}
