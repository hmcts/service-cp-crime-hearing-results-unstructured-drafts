package uk.gov.hmcts.cp.unstructureddrafts.controllers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import uk.gov.hmcts.cp.unstructureddrafts.controllers.exception.Dependency;
import uk.gov.hmcts.cp.unstructureddrafts.controllers.exception.DependencyAccessDeniedException;
import uk.gov.hmcts.cp.unstructureddrafts.controllers.exception.DependencyFailedException;
import uk.gov.hmcts.cp.unstructureddrafts.controllers.exception.DependencyUnavailableException;
import uk.gov.hmcts.cp.unstructureddrafts.controllers.exception.DraftChangedException;
import uk.gov.hmcts.cp.unstructureddrafts.controllers.exception.InvalidDraftException;
import uk.gov.hmcts.cp.unstructureddrafts.controllers.exception.PreconditionRequiredException;
import uk.gov.hmcts.cp.unstructureddrafts.controllers.exception.RulesFailedException;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.RuleError;

/**
 * TS-106 to TS-111 (design 12): every exception becomes its contract problem, with
 * {@code application/problem+json}, a fixed detail and nothing from the exception or the request.
 * Runs the handler in a standalone MockMvc so binding exceptions are the ones Spring really raises.
 */
class GlobalExceptionHandlerTest {

    private static final String MARKER = "SYNTH-MESSAGE-MARKER";
    private static final UUID SAVER = UUID.fromString("9a2e0000-0000-4000-8000-0000000000aa");
    private static final Instant SAVED_AT = Instant.parse("2026-12-01T10:00:00.123456Z");

    private final ThrowingController controller = new ThrowingController();
    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller)
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();

    private final Logger handlerLogger = (Logger) LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

    @BeforeEach
    void captureLogs() {
        logs.start();
        handlerLogger.addAppender(logs);
    }

    @AfterEach
    void releaseLogs() {
        handlerLogger.detachAppender(logs);
    }

    static Stream<Arguments> thrownExceptions() {
        return Stream.of(
                Arguments.of(supply(() -> new InvalidDraftException(MARKER)), 400, "INVALID_REQUEST"),
                Arguments.of(supply(() -> new HttpMessageNotReadableException(MARKER,
                        new MockHttpInputMessage(MARKER.getBytes(StandardCharsets.UTF_8)))), 400, "INVALID_REQUEST"),
                Arguments.of(supply(() -> new ConstraintViolationException(MARKER, Set.of())), 400, "INVALID_REQUEST"),
                Arguments.of(supply(PreconditionRequiredException::new), 428, "PRECONDITION_REQUIRED"),
                Arguments.of(supply(() -> new DraftChangedException(SAVER, SAVED_AT)), 409, "DRAFT_CHANGED"),
                Arguments.of(supply(() -> new RulesFailedException(List.of(rule("REASON_REQUIRED")))), 422,
                        "RULES_FAILED"),
                Arguments.of(supply(() -> new DependencyAccessDeniedException(Dependency.HEARING)), 403,
                        "DEPENDENCY_ACCESS_DENIED"),
                Arguments.of(supply(() -> new DependencyFailedException(Dependency.HEARING,
                        new IllegalStateException(MARKER))), 502, "DEPENDENCY_FAILED"),
                Arguments.of(supply(() -> new DependencyFailedException(Dependency.REFERENCE_DATA)), 502,
                        "DEPENDENCY_FAILED"),
                Arguments.of(supply(() -> new DependencyUnavailableException(Dependency.HEARING,
                        new IllegalStateException(MARKER))), 503, "HEARING_UNAVAILABLE"),
                Arguments.of(supply(() -> new DependencyUnavailableException(Dependency.REFERENCE_DATA)), 503,
                        "DEPENDENCY_UNAVAILABLE"),
                Arguments.of(supply(() -> new HttpMediaTypeNotAcceptableException(MARKER)), 406, "NOT_ACCEPTABLE"),
                Arguments.of(supply(() -> new HttpMediaTypeNotSupportedException(MARKER)), 415,
                        "UNSUPPORTED_MEDIA_TYPE"),
                Arguments.of(supply(() -> new MissingServletRequestParameterException(MARKER, "String")), 400,
                        "INVALID_REQUEST"),
                Arguments.of(supply(() -> new IllegalStateException(MARKER)), 500, "INTERNAL_ERROR"));
    }

    @ParameterizedTest
    @MethodSource("thrownExceptions")
    void handle_eachException_should_answerItsStatusCodeAndModel(final Supplier<Exception> exception,
                                                               final int expectedStatus, final String expectedCode)
            throws Exception {
        controller.toThrow = exception.get();

        final MvcResult result = mockMvc.perform(get("/throw"))
                .andExpect(status().is(expectedStatus))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("about:blank"))
                .andExpect(jsonPath("$.title").value(HttpStatus.valueOf(expectedStatus).getReasonPhrase()))
                .andExpect(jsonPath("$.status").value(expectedStatus))
                .andExpect(jsonPath("$.code").value(expectedCode))
                .andExpect(jsonPath("$.detail").isNotEmpty())
                .andExpect(jsonPath("$.trace").doesNotExist())
                .andExpect(jsonPath("$.exception").doesNotExist())
                .andReturn();

        assertThat(result.getResponse().getContentAsString()).doesNotContain(MARKER);
        assertThat(logText()).doesNotContain(MARKER);
    }

    @Test
    void handle_eachCode_should_giveTheSameFixedDetail() throws Exception {
        controller.toThrow = new InvalidDraftException("first");
        final String first = mockMvc.perform(get("/throw")).andReturn().getResponse().getContentAsString();
        controller.toThrow = new InvalidDraftException("second");
        final String second = mockMvc.perform(get("/throw")).andReturn().getResponse().getContentAsString();

        assertThat(first).isEqualTo(second);
    }

    @Test
    void handle_ifMatchHeaderMissing_should_answer428NotBadRequest() throws Exception {
        mockMvc.perform(post("/headers").header("CJSCPPUID", SAVER.toString()))
                .andExpect(status().isPreconditionRequired())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("PRECONDITION_REQUIRED"))
                .andExpect(jsonPath("$.title").value("Precondition Required"));
    }

    @Test
    void handle_otherRequiredHeaderMissing_should_answer400() throws Exception {
        mockMvc.perform(post("/headers").header("CJSCPPUID", SAVER.toString()).header("If-Match", "\"1\""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void handle_userHeaderMissing_should_answer401Unauthenticated() throws Exception {
        mockMvc.perform(post("/headers").header("If-Match", "\"1\"").header("X-Synthetic", "x"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void handle_userHeaderNotUuid_should_answer401Unauthenticated() throws Exception {
        mockMvc.perform(post("/headers").header("CJSCPPUID", MARKER).header("If-Match", "\"1\"")
                        .header("X-Synthetic", "x"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void handle_pathValueNotUuid_should_answer400WithoutEchoingIt() throws Exception {
        final MvcResult result = mockMvc.perform(get("/items/" + MARKER))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andReturn();

        assertThat(result.getResponse().getContentAsString()).doesNotContain(MARKER);
    }

    @Test
    void handle_bodyFailsBeanValidation_should_answer400WithoutEchoingIt() throws Exception {
        final MvcResult result = mockMvc.perform(post("/body").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"other\":\"" + MARKER + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andReturn();

        assertThat(result.getResponse().getContentAsString()).doesNotContain(MARKER);
    }

    @Test
    void handle_bodyNotJson_should_answer400AndLogClassNameOnly() throws Exception {
        final MvcResult result = mockMvc.perform(post("/body").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\": SYNTH-TEXT-MARKER"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andReturn();

        assertThat(result.getResponse().getContentAsString()).doesNotContain("SYNTH-TEXT-MARKER");
        assertThat(logText()).contains("INVALID_REQUEST", HttpMessageNotReadableException.class.getName())
                .doesNotContain("SYNTH-TEXT-MARKER");
        assertThat(logs.list).allSatisfy(event -> assertThat(event.getThrowableProxy()).isNull());
    }

    @Test
    void handle_unexpectedException_should_answer500WithoutDetail() throws Exception {
        controller.toThrow = new IllegalStateException(MARKER);

        final MvcResult result = mockMvc.perform(get("/throw"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.detail").value("An unexpected error occurred"))
                .andReturn();

        assertThat(result.getResponse().getContentAsString()).doesNotContain(MARKER, "IllegalStateException");
        assertThat(logs.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.ERROR);
            assertThat(event.getThrowableProxy()).isNotNull();
            assertThat(event.getFormattedMessage()).contains(IllegalStateException.class.getName())
                    .doesNotContain(MARKER);
        });
    }

    @Test
    void handle_bindingException_should_logClassNameOnly() throws Exception {
        controller.toThrow = new HttpMessageNotReadableException("SYNTH-TEXT-MARKER",
                new MockHttpInputMessage(new byte[0]));

        mockMvc.perform(get("/throw")).andExpect(status().isBadRequest());

        assertThat(logs.list).singleElement().satisfies(event -> {
            assertThat(event.getFormattedMessage())
                    .contains("INVALID_REQUEST", HttpMessageNotReadableException.class.getName())
                    .doesNotContain("SYNTH-TEXT-MARKER");
            assertThat(event.getThrowableProxy()).isNull();
        });
    }

    @Test
    void handle_dependencyFailure_should_logCauseClassNameButNotItsMessage() throws Exception {
        controller.toThrow = new DependencyFailedException(Dependency.HEARING, new IllegalStateException(MARKER));

        mockMvc.perform(get("/throw")).andExpect(status().isBadGateway());

        assertThat(logs.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage()).contains("DEPENDENCY_FAILED", "HEARING",
                    IllegalStateException.class.getName()).doesNotContain(MARKER);
            assertThat(event.getThrowableProxy()).isNull();
        });
    }

    @Test
    void handle_draftChangedWithoutSaver_should_omitSaverFields() throws Exception {
        controller.toThrow = new DraftChangedException();

        final MvcResult result = mockMvc.perform(get("/throw"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DRAFT_CHANGED"))
                .andExpect(jsonPath("$.updatedBy").doesNotExist())
                .andExpect(jsonPath("$.updatedAt").doesNotExist())
                .andExpect(jsonPath("$.instance").doesNotExist())
                .andReturn();

        assertThat(result.getResponse().getContentAsString()).doesNotContain("null");
    }

    @Test
    void handle_draftChangedWithSaver_should_includeSaverFields() throws Exception {
        controller.toThrow = new DraftChangedException(SAVER, SAVED_AT);

        mockMvc.perform(get("/throw"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.updatedBy").value(SAVER.toString()))
                .andExpect(jsonPath("$.updatedAt").value("2026-12-01T10:00:00.123456Z"));
    }

    @Test
    void handle_rulesFailed_should_listAllErrorsInOrder() throws Exception {
        controller.toThrow = new RulesFailedException(List.of(
                rule("HEARING_DAY_NOT_FOUND"),
                new RuleError("TEXT_TOO_LONG", "cases[0].defendants[0].offences[1].text",
                        "Result must be 10,000 characters or fewer"),
                new RuleError("REASON_REQUIRED", "reasonForUse", "Select a reason for use")));

        mockMvc.perform(get("/throw"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("RULES_FAILED"))
                .andExpect(jsonPath("$.detail").value("The request breaks one or more business rules"))
                .andExpect(jsonPath("$.errors.length()").value(3))
                .andExpect(jsonPath("$.errors[0].code").value("HEARING_DAY_NOT_FOUND"))
                .andExpect(jsonPath("$.errors[0].field").doesNotExist())
                .andExpect(jsonPath("$.errors[1].code").value("TEXT_TOO_LONG"))
                .andExpect(jsonPath("$.errors[1].field").value("cases[0].defendants[0].offences[1].text"))
                .andExpect(jsonPath("$.errors[2].code").value("REASON_REQUIRED"))
                .andExpect(jsonPath("$.errors[2].message").value("Select a reason for use"));
    }

    @Test
    void handle_dependencyAccessDenied_should_answerProblemWithoutHearingData() throws Exception {
        final DependencyAccessDeniedException denied = new DependencyAccessDeniedException(Dependency.HEARING,
                new IllegalStateException(MARKER));
        assertThat(denied.getDependency()).isEqualTo(Dependency.HEARING);
        controller.toThrow = denied;

        final MvcResult result = mockMvc.perform(get("/throw"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("DEPENDENCY_ACCESS_DENIED"))
                .andReturn();

        assertThat(result.getResponse().getContentAsString()).doesNotContain(MARKER);
    }

    @Test
    void handle_springExceptionWithOwnStatus_should_keepThatStatus() throws Exception {
        controller.toThrow = new ResponseStatusException(HttpStatus.NOT_FOUND, MARKER);

        final MvcResult result = mockMvc.perform(get("/throw"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andReturn();

        assertThat(result.getResponse().getContentAsString()).doesNotContain(MARKER, "INTERNAL_ERROR");
    }

    @Test
    void handle_methodNotAllowed_should_keep405AndItsAllowHeader() throws Exception {
        mockMvc.perform(post("/throw"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string("Allow", "GET"))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
    }

    @Test
    void handle_springExceptionWithServerErrorStatus_should_answerInternalError() throws Exception {
        controller.toThrow = new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, MARKER);

        mockMvc.perform(get("/throw"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));
    }

    @Test
    void handle_rulesFailedList_should_beACopy() {
        final List<RuleError> errors = new ArrayList<>(List.of(rule("REASON_REQUIRED")));
        final RulesFailedException exception = new RulesFailedException(errors);
        errors.clear();

        assertThat(exception.getErrors()).hasSize(1);
    }

    private String logText() {
        final StringBuilder text = new StringBuilder();
        logs.list.forEach(event -> text.append(event.getFormattedMessage()).append('\n'));
        return text.toString();
    }

    private static Supplier<Exception> supply(final Supplier<Exception> supplier) {
        return supplier;
    }

    private static RuleError rule(final String code) {
        return new RuleError(code, null, "Synthetic rule message");
    }

    /** A request body with one required field. */
    record Body(@NotNull String value) {
    }

    /** Raises whatever the test sets, and binds headers, a path and a body as generated interfaces do. */
    @RestController
    static class ThrowingController {

        private Exception toThrow;

        @GetMapping("/throw")
        String raise() throws Exception {
            throw toThrow;
        }

        @PostMapping("/headers")
        String headers(@RequestHeader("CJSCPPUID") final UUID user,
                       @RequestHeader("If-Match") final String ifMatch,
                       @RequestHeader("X-Synthetic") final String other) {
            return "never";
        }

        @GetMapping("/items/{itemId}")
        String item(@PathVariable("itemId") final UUID itemId) {
            return "never";
        }

        @PostMapping("/body")
        String body(@Valid @RequestBody final Body body) {
            return "never";
        }
    }
}
