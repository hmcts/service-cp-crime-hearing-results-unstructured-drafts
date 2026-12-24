package uk.gov.hmcts.cp.unstructureddrafts.controllers.exception;

import java.io.Serial;
import java.time.Instant;
import java.util.UUID;

/**
 * The draft is not the version the caller expected: 409 {@code DRAFT_CHANGED} (FR-012, FR-014).
 *
 * <p>Carries who saved the current version and when, when a row exists; both are absent for a day
 * with nothing saved, and the problem then leaves them out (FR-039).</p>
 */
public class DraftChangedException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final UUID updatedBy;
    private final Instant updatedAt;

    /**
     * Creates the exception for a day with no current row, so no saver to report.
     */
    public DraftChangedException() {
        this(null, null);
    }

    /**
     * Creates the exception with the saver of the current version.
     *
     * @param updatedBy the user ID that saved the current version, or {@code null}
     * @param updatedAt when the current version was saved, or {@code null}
     */
    public DraftChangedException(final UUID updatedBy, final Instant updatedAt) {
        super("The draft has changed");
        this.updatedBy = updatedBy;
        this.updatedAt = updatedAt;
    }

    /**
     * Returns the user ID that saved the current version.
     *
     * @return the user ID, or {@code null} when not known
     */
    public UUID getUpdatedBy() {
        return updatedBy;
    }

    /**
     * Returns when the current version was saved.
     *
     * @return the time, or {@code null} when not known
     */
    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
