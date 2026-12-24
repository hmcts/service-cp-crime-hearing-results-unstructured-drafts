package uk.gov.hmcts.cp.unstructureddrafts.clients.hearing;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.absent;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.exactly;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.http.Fault;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import uk.gov.hmcts.cp.unstructureddrafts.clients.common.CQRSClientProperties;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingSnapshot;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.mapper.HearingDtoMapper;
import uk.gov.hmcts.cp.unstructureddrafts.exception.Dependency;
import uk.gov.hmcts.cp.unstructureddrafts.exception.DependencyAccessDeniedException;
import uk.gov.hmcts.cp.unstructureddrafts.exception.DependencyFailedException;
import uk.gov.hmcts.cp.unstructureddrafts.exception.DependencyUnavailableException;
import uk.gov.hmcts.cp.unstructureddrafts.http.CorrelationIdInterceptor;
import uk.gov.hmcts.cp.unstructureddrafts.http.RestClientFactoryConfig.RestClientFactory;
import uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture;

/**
 * The client against a WireMock server, built as {@code ClientsConfig} builds it (pooled
 * HttpClient 5, retries off), without a Spring context.
 */
class HearingClientImplTest {

    private static final String ACCEPT = "application/vnd.hearing.get.hearing+json";
    private static final String PATH = "/hearing-query-api/query/api/rest/hearing/hearings/{hearingId}";
    private static final UUID HEARING = HearingFixture.HEARING;
    private static final String URL = "/hearing-query-api/query/api/rest/hearing/hearings/" + HEARING;
    private static final String USER = "11111111-1111-4111-8111-111111111111";

    private static final WireMockServer WIREMOCK = new WireMockServer(options().dynamicPort());

    private PoolingHttpClientConnectionManager connectionManager;
    private HearingClient client;

    @BeforeAll
    static void startWireMock() {
        WIREMOCK.start();
    }

    @AfterAll
    static void stopWireMock() {
        WIREMOCK.stop();
    }

    @BeforeEach
    void createClient() {
        WIREMOCK.resetAll();
        connectionManager = PoolingHttpClientConnectionManagerBuilder.create().build();
        final RestClient restClient = new RestClientFactory(connectionManager)
                .build(WIREMOCK.baseUrl(), null, Duration.ofMillis(500), Duration.ofMillis(500));
        client = new HearingClientImpl(restClient,
                new CQRSClientProperties(WIREMOCK.baseUrl(), 500, 500, null),
                new HearingClientConfig(ACCEPT, PATH), new HearingDtoMapper());
    }

    @AfterEach
    void closePool() {
        RequestContextHolder.resetRequestAttributes();
        connectionManager.close();
    }

    @Test
    void read_found_should_callOnceAsTheUserAndReturnTheSnapshot() {
        stub(aResponse().withStatus(200).withHeader("Content-Type", ACCEPT).withBody(HearingFixture.json()));

        final Optional<HearingSnapshot> snapshot = client.getHearing(HEARING, USER);

        assertThat(snapshot).isPresent();
        assertThat(snapshot.get().hearingId()).isEqualTo(HEARING);
        assertThat(snapshot.get().cases()).hasSize(3);
        WIREMOCK.verify(exactly(1), getRequestedFor(urlPathEqualTo(URL))
                .withHeader("CJSCPPUID", equalTo(USER))
                .withHeader("Accept", equalTo(ACCEPT))
                .withHeader(CorrelationIdInterceptor.HEADER, absent()));
    }

    @Test
    void read_inboundCorrelationId_should_beCopied() {
        inboundCorrelationId("corr-1.2:3");
        stub(aResponse().withStatus(200).withHeader("Content-Type", ACCEPT).withBody(HearingFixture.json()));

        client.getHearing(HEARING, USER);

        WIREMOCK.verify(getRequestedFor(urlPathEqualTo(URL))
                .withHeader(CorrelationIdInterceptor.HEADER, equalTo("corr-1.2:3")));
    }

    @Test
    void read_unsafeInboundCorrelationId_should_notBeCopied() {
        inboundCorrelationId("bad id\r\nX: y");
        stub(aResponse().withStatus(200).withHeader("Content-Type", ACCEPT).withBody(HearingFixture.json()));

        client.getHearing(HEARING, USER);

        WIREMOCK.verify(getRequestedFor(urlPathEqualTo(URL)).withHeader(CorrelationIdInterceptor.HEADER, absent()));
    }

    @Test
    void read_noHearingInTheAnswer_should_beNotFound() {
        stub(aResponse().withStatus(200).withHeader("Content-Type", ACCEPT).withBody("{}"));

        assertThat(client.getHearing(HEARING, USER)).isEmpty();
    }

    @Test
    void read_404_should_beNotFound() {
        stub(aResponse().withStatus(404));

        assertThat(client.getHearing(HEARING, USER)).isEmpty();
    }

    @Test
    void read_403_should_throwAccessDenied() {
        stub(aResponse().withStatus(403).withBody("{\"error\":\"SYNTH-BODY-MARKER\"}"));

        assertThatThrownBy(() -> client.getHearing(HEARING, USER))
                .isInstanceOf(DependencyAccessDeniedException.class)
                .hasNoCause()
                .extracting(e -> ((DependencyAccessDeniedException) e).getDependency()).isEqualTo(Dependency.HEARING);
    }

    @Test
    void read_otherErrorStatus_should_throwFailedOnceWithoutRetry() {
        for (final int status : new int[] {401, 400, 500, 503}) {
            WIREMOCK.resetAll();
            stub(aResponse().withStatus(status).withBody("SYNTH-BODY-MARKER"));

            assertThatThrownBy(() -> client.getHearing(HEARING, USER))
                    .isInstanceOf(DependencyFailedException.class)
                    .hasNoCause();
            WIREMOCK.verify(exactly(1), getRequestedFor(urlPathEqualTo(URL)));
        }
    }

    @Test
    void read_errorWithBody_should_logStatusButNotTheBody() {
        final ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        final Logger logger = (Logger) LoggerFactory.getLogger(HearingClientImpl.class);
        logger.addAppender(logs);
        stub(aResponse().withStatus(500).withBody("SYNTH-HEARING-ERROR-BODY"));
        try {
            assertThatThrownBy(() -> client.getHearing(HEARING, USER)).isInstanceOf(DependencyFailedException.class);
        } finally {
            logger.detachAppender(logs);
        }

        assertThat(logs.list).singleElement().extracting(ILoggingEvent::getFormattedMessage).asString()
                .contains("hearingId=" + HEARING, "outcome=failed", "status=500")
                .doesNotContain("SYNTH-HEARING-ERROR-BODY");
    }

    @Test
    void read_unparseableBody_should_throwFailed() {
        stub(aResponse().withStatus(200).withHeader("Content-Type", ACCEPT).withBody("not json"));

        assertThatThrownBy(() -> client.getHearing(HEARING, USER)).isInstanceOf(DependencyFailedException.class);
    }

    @Test
    void read_hearingWithoutId_should_throwFailed() {
        stub(aResponse().withStatus(200).withHeader("Content-Type", ACCEPT)
                .withBody("{\"hearing\":{\"jurisdictionType\":\"MAGISTRATES\"}}"));

        assertThatThrownBy(() -> client.getHearing(HEARING, USER)).isInstanceOf(DependencyFailedException.class);
    }

    @Test
    void read_slowAnswer_should_throwUnavailable() {
        stub(aResponse().withStatus(200).withHeader("Content-Type", ACCEPT).withBody(HearingFixture.json())
                .withFixedDelay(2000));

        assertThatThrownBy(() -> client.getHearing(HEARING, USER))
                .isInstanceOf(DependencyUnavailableException.class)
                .extracting(e -> ((DependencyUnavailableException) e).getDependency()).isEqualTo(Dependency.HEARING);
        WIREMOCK.verify(exactly(1), getRequestedFor(urlPathEqualTo(URL)));
    }

    @Test
    void read_connectionDropped_should_throwUnavailableWithoutRetry() {
        stub(aResponse().withFault(Fault.EMPTY_RESPONSE));

        assertThatThrownBy(() -> client.getHearing(HEARING, USER)).isInstanceOf(DependencyUnavailableException.class);
        WIREMOCK.verify(exactly(1), getRequestedFor(urlPathEqualTo(URL)));
    }

    @Test
    void read_nothingListening_should_throwUnavailable() {
        final RestClient refused = new RestClientFactory(connectionManager)
                .build("http://localhost:1", null, Duration.ofMillis(500), Duration.ofMillis(500));
        final HearingClient refusedClient = new HearingClientImpl(refused,
                new CQRSClientProperties("http://localhost:1", 500, 500, null),
                new HearingClientConfig(ACCEPT, PATH), new HearingDtoMapper());

        assertThatThrownBy(() -> refusedClient.getHearing(HEARING, USER))
                .isInstanceOf(DependencyUnavailableException.class);
    }

    private static void stub(final ResponseDefinitionBuilder response) {
        WIREMOCK.stubFor(get(urlPathEqualTo(URL)).willReturn(response));
    }

    private static void inboundCorrelationId(final String value) {
        final MockHttpServletRequest inbound = new MockHttpServletRequest();
        inbound.addHeader(CorrelationIdInterceptor.HEADER, value);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(inbound));
    }
}
