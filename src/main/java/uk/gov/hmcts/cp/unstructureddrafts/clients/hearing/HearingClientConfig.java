package uk.gov.hmcts.cp.unstructureddrafts.clients.hearing;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The hearing query API ({@code cqrs.client.hearing}, as CDKS).
 *
 * @param getHearingAcceptHeader the Accept header of {@code hearing.get.hearing}
 * @param getHearingPath the path of {@code hearing.get.hearing}, with a {@code {hearingId}} variable
 */
@ConfigurationProperties(prefix = "cqrs.client.hearing")
public record HearingClientConfig(
        String getHearingAcceptHeader,
        String getHearingPath) {
}
