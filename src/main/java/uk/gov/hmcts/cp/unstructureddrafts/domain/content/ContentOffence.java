package uk.gov.hmcts.cp.unstructureddrafts.domain.content;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.UUID;

/**
 * An offence in the draft tree, under a defendant or (cloned) under an application. Number, title
 * and wording are stored as the UI sent them (FR-026); text is the result entered.
 * {@link #toString()} prints the ID only.
 *
 * @param offenceId the offence
 * @param number the offence number, as sent
 * @param title the offence title, as sent
 * @param wording the offence wording, as sent, or {@code null}
 * @param text the result entered, or {@code null}
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public record ContentOffence(UUID offenceId, String number, String title, String wording, String text) {

    @Override
    public String toString() {
        return "ContentOffence[offenceId=" + offenceId + "]";
    }
}
