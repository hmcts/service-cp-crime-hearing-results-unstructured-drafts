package uk.gov.hmcts.cp.unstructureddrafts.controllers;

import jakarta.validation.ConstraintViolationException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import uk.gov.hmcts.cp.unstructureddrafts.controllers.exception.Dependency;
import uk.gov.hmcts.cp.unstructureddrafts.controllers.exception.DependencyAccessDeniedException;
import uk.gov.hmcts.cp.unstructureddrafts.controllers.exception.DependencyFailedException;
import uk.gov.hmcts.cp.unstructureddrafts.controllers.exception.DependencyUnavailableException;
import uk.gov.hmcts.cp.unstructureddrafts.controllers.exception.DraftChangedException;
import uk.gov.hmcts.cp.unstructureddrafts.controllers.exception.InvalidDraftException;
import uk.gov.hmcts.cp.unstructureddrafts.controllers.exception.PreconditionRequiredException;
import uk.gov.hmcts.cp.unstructureddrafts.controllers.exception.RulesFailedException;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.CodedProblem;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ConflictProblem;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.Problem;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.RulesProblem;

/**
 * Turns every exception a controller raises into an RFC 9457 problem with the contract's
 * {@code code} (FR-038, design 12).
 *
 * <p>Every body is one of the contract's models ({@link CodedProblem}, {@link Problem},
 * {@link ConflictProblem}, {@link RulesProblem}) sent as {@code application/problem+json}, with
 * {@code type} {@code about:blank}, the status's reason phrase as {@code title}, and a fixed
 * {@code detail} per code. Nothing from an exception message or the request is ever returned or
 * logged: a binding or validation message can quote result text (NFR-001). Refusals (4xx) are
 * logged with the code and the exception class name only; dependency failures also name the
 * dependency and the cause's class; only an unexpected exception is logged with its stack
 * trace.</p>
 *
 * <p>Spring's own exceptions that carry their own status (for example 404 and 405) keep it, and
 * their headers, rather than becoming 500. Unknown JSON properties are not an error, so there is
 * no handler for them (ADR-012). The filters' own 401, 403, 406 and 415 responses are written
 * before any controller runs and do not come through here.</p>
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final String ABOUT_BLANK = "about:blank";

    /** The user ID header the IDAM gateway sets; the filters refuse a request without it first. */
    private static final String USER_ID_HEADER = "CJSCPPUID";

    /**
     * A missing required header: {@code If-Match} is 428 (FR-011), the user ID 401, any other 400.
     *
     * @param exception the binding exception
     * @return the problem
     */
    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<Object> handleMissingHeader(final MissingRequestHeaderException exception) {
        final String header = exception.getHeaderName();
        final ProblemCode code;
        if (HttpHeaders.IF_MATCH.equalsIgnoreCase(header)) {
            code = ProblemCode.PRECONDITION_REQUIRED;
        } else if (USER_ID_HEADER.equalsIgnoreCase(header)) {
            code = ProblemCode.UNAUTHENTICATED;
        } else {
            code = ProblemCode.INVALID_REQUEST;
        }
        return refuse(code, exception);
    }

    /**
     * A path, header or parameter value of the wrong type: 401 for the user ID, 400 otherwise.
     *
     * @param exception the binding exception
     * @return the problem
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Object> handleTypeMismatch(final MethodArgumentTypeMismatchException exception) {
        final ProblemCode code = USER_ID_HEADER.equalsIgnoreCase(exception.getName())
                ? ProblemCode.UNAUTHENTICATED
                : ProblemCode.INVALID_REQUEST;
        return refuse(code, exception);
    }

    /**
     * A malformed request: not JSON, a wrong type, a schema rule or a structure rule broken (400).
     *
     * @param exception the binding, validation or structure exception
     * @return the problem
     */
    @ExceptionHandler({
        HttpMessageNotReadableException.class,
        MethodArgumentNotValidException.class,
        HandlerMethodValidationException.class,
        ConstraintViolationException.class,
        InvalidDraftException.class})
    public ResponseEntity<Object> handleInvalidRequest(final Exception exception) {
        return refuse(ProblemCode.INVALID_REQUEST, exception);
    }

    /**
     * A blank {@code If-Match} (428, ADR-008).
     *
     * @param exception the exception
     * @return the problem
     */
    @ExceptionHandler(PreconditionRequiredException.class)
    public ResponseEntity<Object> handlePreconditionRequired(final PreconditionRequiredException exception) {
        return refuse(ProblemCode.PRECONDITION_REQUIRED, exception);
    }

    /**
     * Hearing refused the user (403); the body holds nothing from hearing.
     *
     * @param exception the exception
     * @return the problem
     */
    @ExceptionHandler(DependencyAccessDeniedException.class)
    public ResponseEntity<Object> handleDependencyAccessDenied(final DependencyAccessDeniedException exception) {
        return refuse(ProblemCode.DEPENDENCY_ACCESS_DENIED, exception);
    }

    /**
     * The draft is not the expected version (409), with its saver when known (FR-039).
     *
     * @param exception the exception
     * @return the problem
     */
    @ExceptionHandler(DraftChangedException.class)
    public ResponseEntity<Object> handleDraftChanged(final DraftChangedException exception) {
        final ProblemCode code = ProblemCode.DRAFT_CHANGED;
        logRefusal(code, exception);
        final ConflictProblem body = new ConflictProblem()
                .type(ABOUT_BLANK)
                .title(code.status.getReasonPhrase())
                .status(code.status.value())
                .detail(code.detail)
                .code(code.name())
                .updatedBy(exception.getUpdatedBy())
                .updatedAt(exception.getUpdatedAt());
        return respond(code.status, HttpHeaders.EMPTY, body);
    }

    /**
     * Business rules failed (422), every rule listed in order (FR-034).
     *
     * @param exception the exception
     * @return the problem
     */
    @ExceptionHandler(RulesFailedException.class)
    public ResponseEntity<Object> handleRulesFailed(final RulesFailedException exception) {
        final ProblemCode code = ProblemCode.RULES_FAILED;
        logRefusal(code, exception);
        final RulesProblem body = new RulesProblem()
                .type(ABOUT_BLANK)
                .title(code.status.getReasonPhrase())
                .status(code.status.value())
                .detail(code.detail)
                .code(code.name())
                .errors(new ArrayList<>(exception.getErrors()));
        return respond(code.status, HttpHeaders.EMPTY, body);
    }

    /**
     * A dependency answered with an error or an unusable response (502).
     *
     * @param exception the exception
     * @return the problem
     */
    @ExceptionHandler(DependencyFailedException.class)
    public ResponseEntity<Object> handleDependencyFailed(final DependencyFailedException exception) {
        return dependencyProblem(ProblemCode.DEPENDENCY_FAILED, exception.getDependency(), exception);
    }

    /**
     * A dependency could not be reached in time (503); hearing has its own code.
     *
     * @param exception the exception
     * @return the problem
     */
    @ExceptionHandler(DependencyUnavailableException.class)
    public ResponseEntity<Object> handleDependencyUnavailable(final DependencyUnavailableException exception) {
        final ProblemCode code = exception.getDependency() == Dependency.HEARING
                ? ProblemCode.HEARING_UNAVAILABLE
                : ProblemCode.DEPENDENCY_UNAVAILABLE;
        return dependencyProblem(code, exception.getDependency(), exception);
    }

    /**
     * Anything else: a Spring exception with its own status keeps it (T-1-5); any other exception
     * is 500 {@code INTERNAL_ERROR} with no message or stack trace in the body.
     *
     * @param exception the exception
     * @return the problem
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> handleOther(final Exception exception) {
        return exception instanceof ErrorResponse errorResponse
                ? ownStatusProblem(errorResponse, exception)
                : unexpectedProblem(exception);
    }

    private ResponseEntity<Object> ownStatusProblem(final ErrorResponse errorResponse, final Exception exception) {
        final HttpStatus status = HttpStatus.valueOf(errorResponse.getStatusCode().value());
        final Optional<ProblemCode> known = ProblemCode.forStatus(status);
        final String code = known.map(ProblemCode::name).orElse(status.name());
        final String detail = known.map(problemCode -> problemCode.detail).orElse(status.getReasonPhrase());
        if (status.is5xxServerError()) {
            log.error("Request failed with {} {} ({})", status.value(), code, exception.getClass().getName());
        } else {
            log.info("Request refused with {} {} ({})", status.value(), code, exception.getClass().getName());
        }
        return respond(status, errorResponse.getHeaders(), codedProblem(status, code, detail));
    }

    private ResponseEntity<Object> unexpectedProblem(final Exception exception) {
        final ProblemCode code = ProblemCode.INTERNAL_ERROR;
        log.error("Unexpected error, answered {} {} ({})", code.status.value(), code.name(),
                exception.getClass().getName(), exception);
        return respond(code.status, HttpHeaders.EMPTY, codedProblem(code.status, code.name(), code.detail));
    }

    private ResponseEntity<Object> dependencyProblem(final ProblemCode code, final Dependency dependency,
                                                     final RuntimeException exception) {
        final Throwable cause = exception.getCause();
        log.warn("Dependency {} failed, answered {} {} ({}, cause {})", dependency, code.status.value(), code.name(),
                exception.getClass().getName(), cause == null ? "none" : cause.getClass().getName());
        return respond(code.status, HttpHeaders.EMPTY, codedProblem(code.status, code.name(), code.detail));
    }

    private ResponseEntity<Object> refuse(final ProblemCode code, final Exception exception) {
        logRefusal(code, exception);
        final Object body = code.plainProblem
                ? new Problem()
                        .type(ABOUT_BLANK)
                        .title(code.status.getReasonPhrase())
                        .status(code.status.value())
                        .detail(code.detail)
                        .code(code.name())
                : codedProblem(code.status, code.name(), code.detail);
        return respond(code.status, HttpHeaders.EMPTY, body);
    }

    private static void logRefusal(final ProblemCode code, final Exception exception) {
        log.info("Request refused with {} {} ({})", code.status.value(), code.name(), exception.getClass().getName());
    }

    private static CodedProblem codedProblem(final HttpStatus status, final String code, final String detail) {
        return new CodedProblem()
                .type(ABOUT_BLANK)
                .title(status.getReasonPhrase())
                .status(status.value())
                .detail(detail)
                .code(code);
    }

    private static ResponseEntity<Object> respond(final HttpStatus status, final HttpHeaders headers,
                                                  final Object body) {
        return ResponseEntity.status(status)
                .headers(headers)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(body);
    }

    /**
     * The contract's codes this handler gives, each with its status and fixed detail.
     */
    private enum ProblemCode {
        INVALID_REQUEST(HttpStatus.BAD_REQUEST, "The request is not valid", false, true),
        UNAUTHENTICATED(HttpStatus.UNAUTHORIZED, "The request does not identify a valid user", true, false),
        DEPENDENCY_ACCESS_DENIED(HttpStatus.FORBIDDEN, "A service this request depends on refused the user",
                true, false),
        NOT_ACCEPTABLE(HttpStatus.NOT_ACCEPTABLE, "The response cannot be given in an acceptable media type",
                false, true),
        DRAFT_CHANGED(HttpStatus.CONFLICT, "The draft has changed since it was loaded", false, false),
        UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "The request media type is not supported",
                false, true),
        RULES_FAILED(HttpStatus.UNPROCESSABLE_CONTENT, "The request breaks one or more business rules", false, false),
        PRECONDITION_REQUIRED(HttpStatus.PRECONDITION_REQUIRED, "The If-Match header is required", false, false),
        INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred", false, true),
        DEPENDENCY_FAILED(HttpStatus.BAD_GATEWAY, "A service this request depends on failed", false, false),
        HEARING_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "The hearing service is unavailable", false, false),
        DEPENDENCY_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "A service this request depends on is unavailable",
                false, false);

        private final HttpStatus status;
        private final String detail;
        /** The contract answers with {@link Problem} rather than {@link CodedProblem}. */
        private final boolean plainProblem;
        /** The code for a Spring exception that carries this status. */
        private final boolean defaultForStatus;

        ProblemCode(final HttpStatus status, final String detail, final boolean plainProblem,
                    final boolean defaultForStatus) {
            this.status = status;
            this.detail = detail;
            this.plainProblem = plainProblem;
            this.defaultForStatus = defaultForStatus;
        }

        private static Optional<ProblemCode> forStatus(final HttpStatus status) {
            return Arrays.stream(values())
                    .filter(code -> code.defaultForStatus && code.status == status)
                    .findFirst();
        }
    }
}
