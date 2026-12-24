package uk.gov.hmcts.cp.unstructureddrafts.clients.hearing;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import uk.gov.hmcts.cp.unstructureddrafts.clients.common.CQRSClientProperties;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingResponse;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingSnapshot;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.mapper.HearingDtoMapper;
import uk.gov.hmcts.cp.unstructureddrafts.exception.Dependency;
import uk.gov.hmcts.cp.unstructureddrafts.exception.DependencyAccessDeniedException;
import uk.gov.hmcts.cp.unstructureddrafts.exception.DependencyFailedException;
import uk.gov.hmcts.cp.unstructureddrafts.exception.DependencyUnavailableException;

/**
 * Calls {@code hearing.get.hearing} as the user (as CDKS {@code HearingClientImpl}) and maps each
 * failure to the contract's error (design 6.4, ADR-004). Registered once, by
 * {@code ClientsConfig}.
 *
 * <p>Logs the hearing ID, the outcome and the HTTP status only, never the body. The exceptions it
 * throws carry no cause: a response exception's message can quote the body.</p>
 */
@Slf4j
public class HearingClientImpl implements HearingClient {

    private final RestClient restClient;
    private final String acceptHeader;
    private final String cppuidHeaderName;
    private final String hearingPath;
    private final HearingDtoMapper mapper;

    /**
     * Creates the client.
     *
     * @param restClient the gateway client
     * @param rootProps the gateway settings
     * @param hearingProps the hearing settings
     * @param mapper builds the snapshot
     */
    public HearingClientImpl(final RestClient restClient,
                             final CQRSClientProperties rootProps,
                             final HearingClientConfig hearingProps,
                             final HearingDtoMapper mapper) {
        this.restClient = Objects.requireNonNull(restClient, "restClient");
        this.acceptHeader = Objects.requireNonNull(hearingProps.getHearingAcceptHeader(), "acceptHeader");
        this.cppuidHeaderName = Objects.requireNonNull(rootProps.headers().cjsCppuid(), "cjsCppuidHeader");
        this.hearingPath = Objects.requireNonNull(hearingProps.getHearingPath(), "hearingPath");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
    }

    @Override
    public Optional<HearingSnapshot> getHearing(final UUID hearingId, final String userId) {
        final Optional<HearingResponse> response = fetch(hearingId, userId);
        final Optional<HearingSnapshot> snapshot;
        if (response.isEmpty() || response.get().hearing() == null) {
            log.warn("Hearing not found hearingId={} outcome=not_found", hearingId);
            snapshot = Optional.empty();
        } else if (response.get().hearing().id() == null) {
            log.warn("Hearing call failed hearingId={} outcome=no_hearing_id status=200", hearingId);
            throw new DependencyFailedException(Dependency.HEARING);
        } else {
            snapshot = Optional.of(mapper.toSnapshot(response.get().hearing()));
        }
        return snapshot;
    }

    /**
     * Makes the one call. 404 is "not found" (empty); 403 is the user refused; a timeout or no
     * connection is unavailable; anything else, or a body that cannot be read, is a failure.
     */
    private Optional<HearingResponse> fetch(final UUID hearingId, final String userId) {
        HearingResponse response = null;
        try {
            response = restClient.get()
                    .uri(hearingPath, hearingId)
                    .header(cppuidHeaderName, userId)
                    .header(HttpHeaders.ACCEPT, acceptHeader)
                    .retrieve()
                    .body(HearingResponse.class);
        } catch (final RestClientResponseException e) {
            final int status = e.getStatusCode().value();
            if (status == HttpStatus.FORBIDDEN.value()) {
                log.warn("Hearing refused the user hearingId={} outcome=forbidden status={}", hearingId, status);
                throw new DependencyAccessDeniedException(Dependency.HEARING);
            } else if (status != HttpStatus.NOT_FOUND.value()) {
                log.warn("Hearing call failed hearingId={} outcome=failed status={}", hearingId, status);
                throw new DependencyFailedException(Dependency.HEARING);
            }
        } catch (final ResourceAccessException e) {
            log.warn("Hearing call failed hearingId={} outcome=unavailable error={}", hearingId,
                    e.getClass().getSimpleName());
            throw new DependencyUnavailableException(Dependency.HEARING);
        } catch (final RestClientException e) {
            log.warn("Hearing call failed hearingId={} outcome=unreadable error={}", hearingId,
                    e.getClass().getSimpleName());
            throw new DependencyFailedException(Dependency.HEARING);
        }
        return Optional.ofNullable(response);
    }
}
