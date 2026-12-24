package uk.gov.hmcts.cp.unstructureddrafts.controllers.exception;

import java.io.Serial;

/**
 * A dependency answered with an error or an unusable response: 502 {@code DEPENDENCY_FAILED}
 * (FR-027, FR-033).
 *
 * <p>The cause is kept for diagnosis but never returned or logged with its message: a dependency's
 * error can quote hearing data.</p>
 */
public class DependencyFailedException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final Dependency dependency;

    /**
     * Creates the exception.
     *
     * @param dependency the dependency concerned
     */
    public DependencyFailedException(final Dependency dependency) {
        this(dependency, null);
    }

    /**
     * Creates the exception with its cause.
     *
     * @param dependency the dependency concerned
     * @param cause what the client saw, or {@code null}
     */
    public DependencyFailedException(final Dependency dependency, final Throwable cause) {
        super(dependency + " failed", cause);
        this.dependency = dependency;
    }

    /**
     * Returns the dependency concerned.
     *
     * @return the dependency
     */
    public Dependency getDependency() {
        return dependency;
    }
}
