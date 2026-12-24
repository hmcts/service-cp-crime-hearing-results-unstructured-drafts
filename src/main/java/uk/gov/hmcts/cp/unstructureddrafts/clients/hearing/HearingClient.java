package uk.gov.hmcts.cp.unstructureddrafts.clients.hearing;

import java.util.Optional;
import java.util.UUID;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingSnapshot;

/**
 * The hearing query API (LLD 4.2, 5).
 */
public interface HearingClient {

    /**
     * Reads a hearing as the given user ({@code hearing.get.hearing}), so hearing's own access rules
     * decide what the user sees. One call, no retry.
     *
     * @param hearingId the hearing
     * @param userId the user to call as, sent as {@code CJSCPPUID}
     * @return the hearing, or empty when hearing does not know it ({@code 404}, or no {@code hearing})
     * @throws uk.gov.hmcts.cp.unstructureddrafts.exception.DependencyAccessDeniedException hearing
     *         refused the user ({@code 403})
     * @throws uk.gov.hmcts.cp.unstructureddrafts.exception.DependencyUnavailableException timeout or
     *         no connection
     * @throws uk.gov.hmcts.cp.unstructureddrafts.exception.DependencyFailedException any other error
     *         or an unreadable answer
     */
    Optional<HearingSnapshot> getHearing(UUID hearingId, String userId);
}
