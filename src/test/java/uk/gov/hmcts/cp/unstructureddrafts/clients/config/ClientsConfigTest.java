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
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.HearingClient;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.mapper.HearingDtoMapper;
import uk.gov.hmcts.cp.unstructureddrafts.http.RestClientFactoryConfig;
import uk.gov.hmcts.cp.unstructureddrafts.http.RestClientFactoryConfig.RestClientFactory;

class ClientsConfigTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
            .withUserConfiguration(RestClientFactoryConfig.class, ClientsConfig.class, HearingDtoMapper.class)
            .withPropertyValues("cqrs.client.base-url=http://localhost:8080");

    @Test
    void start_withHearingSettings_should_createTheHearingClient() {
        runner.withPropertyValues(
                        "cqrs.client.hearing.get-hearing-accept-header=application/vnd.hearing.get.hearing+json",
                        "cqrs.client.hearing.get-hearing-path=/hearing-query-api/query/api/rest/hearing/hearings/{hearingId}")
                .run(context -> assertThat(context).hasSingleBean(HearingClient.class));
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
        final RestClientFactory factory = new RestClientFactory();
        final RestClient restClient = factory.build("http://localhost:1", Map.of("X-Synthetic", "1"),
                Duration.ofMillis(200), Duration.ofMillis(200));

        factory.close();

        assertThatThrownBy(() -> restClient.get().uri("/").retrieve().toBodilessEntity())
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("shut down");
    }
}
