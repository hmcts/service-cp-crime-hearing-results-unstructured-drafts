package uk.gov.hmcts.cp.unstructureddrafts.domain.content;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/**
 * The draft tree stored in {@code submission.content} (jsonb), {@code schemaVersion} 1 (design 5.2).
 *
 * <p>It holds what the user entered: the cases and applications in the order sent, and the
 * announced time exactly as typed, absent when not sent (ADR-001). It never holds case URNs or
 * names (ADR-006); priority and reason for use live in their own columns. Absent values are left
 * out of the JSON, and unknown properties are ignored on read, so a later schema version can add
 * fields without breaking older rows. {@link #toString()} prints IDs only (NFR-001).</p>
 *
 * @param schemaVersion the version of this shape, {@value #SCHEMA_VERSION}
 * @param announcedTime the announced time as entered, or {@code null}
 * @param cases the cases, in the order sent
 * @param applications the applications, in the order sent
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public record SubmissionContent(
        int schemaVersion,
        String announcedTime,
        List<ContentCase> cases,
        List<ContentApplication> applications) {

    /** The schema version this service writes. */
    public static final int SCHEMA_VERSION = 1;

    @Override
    public String toString() {
        return "SubmissionContent[schemaVersion=" + schemaVersion + ", cases=" + cases
                + ", applications=" + applications + "]";
    }
}
