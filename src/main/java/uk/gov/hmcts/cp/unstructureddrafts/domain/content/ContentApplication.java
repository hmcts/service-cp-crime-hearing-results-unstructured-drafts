package uk.gov.hmcts.cp.unstructureddrafts.domain.content;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.UUID;

/**
 * An application in the draft tree, with its cloned offences. {@link #toString()} prints IDs only.
 *
 * @param applicationId the application
 * @param title the application title, as sent
 * @param subjectDefendantId the defendant the application is about
 * @param linkedCaseIds the cases of this hearing it is linked to
 * @param text the result entered for the application, or {@code null}
 * @param offences the cloned offences, in the order sent
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public record ContentApplication(UUID applicationId, String title, UUID subjectDefendantId,
                                 List<UUID> linkedCaseIds, String text, List<ContentOffence> offences) {

    @Override
    public String toString() {
        return "ContentApplication[applicationId=" + applicationId + ", subjectDefendantId=" + subjectDefendantId
                + ", linkedCaseIds=" + linkedCaseIds + ", offences=" + offences + "]";
    }
}
