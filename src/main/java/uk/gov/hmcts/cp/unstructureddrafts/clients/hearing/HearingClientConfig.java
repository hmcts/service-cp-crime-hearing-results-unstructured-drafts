package uk.gov.hmcts.cp.unstructureddrafts.clients.hearing;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * The hearing query API ({@code cqrs.client.hearing}, as CDKS). Both values are required: the
 * application does not start without them (set in {@code application-clients.yml}).
 *
 * @param getHearingAcceptHeader the Accept header of {@code hearing.get.hearing}
 * @param getHearingPath the path of {@code hearing.get.hearing}, with a {@code {hearingId}} variable
 */
@Validated
@ConfigurationProperties(prefix = "cqrs.client.hearing")
public record HearingClientConfig(
        @NotBlank String getHearingAcceptHeader,
        @NotBlank String getHearingPath) {
}
