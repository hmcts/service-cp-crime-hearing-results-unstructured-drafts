package uk.gov.hmcts.cp.unstructureddrafts.domain.content;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.UUID;

/**
 * A defendant in the draft tree: its ID, whether it is selected and its offences, never its name
 * (ADR-006).
 *
 * @param defendantId the defendant
 * @param selected whether results are entered for the defendant
 * @param offences the offences, in the order sent
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public record ContentDefendant(UUID defendantId, boolean selected, List<ContentOffence> offences) {

    @Override
    public String toString() {
        return "ContentDefendant[defendantId=" + defendantId + ", selected=" + selected
                + ", offences=" + offences + "]";
    }
}
