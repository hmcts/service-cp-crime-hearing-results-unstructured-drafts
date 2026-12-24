package uk.gov.hmcts.cp.unstructureddrafts.controllers.exception;

import java.io.Serial;

/**
 * A dependency refused the user: 403 {@code DEPENDENCY_ACCESS_DENIED} (FR-027). The problem holds
 * nothing from the dependency.
 *
 * <p>The cause is kept for diagnosis but never returned or logged with its message: a dependency's
 * error can quote hearing data.</p>
 */
public class DependencyAccessDeniedException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final Dependency dependency;

    /**
     * Creates the exception.
     *
     * @param dependency the dependency concerned
     */
    public DependencyAccessDeniedException(final Dependency dependency) {
        this(dependency, null);
    }

    /**
     * Creates the exception with its cause.
     *
     * @param dependency the dependency concerned
     * @param cause what the client saw, or {@code null}
     */
    public DependencyAccessDeniedException(final Dependency dependency, final Throwable cause) {
        super(dependency + " refused the user", cause);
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
