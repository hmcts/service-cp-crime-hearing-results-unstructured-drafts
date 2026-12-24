package uk.gov.hmcts.cp.unstructureddrafts.domain.content;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.UUID;

/**
 * A case in the draft tree: its ID and defendants, never its URN (ADR-006).
 *
 * @param caseId the case
 * @param defendants the defendants, in the order sent
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public record ContentCase(UUID caseId, List<ContentDefendant> defendants) {

    @Override
    public String toString() {
        return "ContentCase[caseId=" + caseId + ", defendants=" + defendants + "]";
    }
}
