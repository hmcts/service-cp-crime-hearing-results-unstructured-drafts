package uk.gov.hmcts.cp.unstructureddrafts.services;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import uk.gov.hmcts.cp.unstructureddrafts.exception.InvalidDraftException;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.DraftContent;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ResultApplication;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ResultCase;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ResultDefendant;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ResultOffence;

class DraftStructureValidatorTest {

    private static final ResultOffence OFFENCE = ResultOffence.builder().offenceId(UUID.randomUUID()).build();

    private final DraftStructureValidator validator = new DraftStructureValidator();

    @Test
    void check_validTrees_should_pass() {
        assertThatCode(() -> validator.check(withCase(defendant(true, OFFENCE), defendant(false))))
                .doesNotThrowAnyException();
        assertThatCode(() -> validator.check(DraftContent.builder()
                .applications(List.of(ResultApplication.builder().applicationId(UUID.randomUUID()).build()))
                .build())).doesNotThrowAnyException();
    }

    @Test
    void check_eachBrokenRule_should_throwInvalid() {
        assertThatThrownBy(() -> validator.check(DraftContent.builder().build()))
                .isInstanceOf(InvalidDraftException.class);
        assertThatThrownBy(() -> validator.check(withCase(defendant(false))))
                .isInstanceOf(InvalidDraftException.class);
        assertThatThrownBy(() -> validator.check(withCase(defendant(true))))
                .isInstanceOf(InvalidDraftException.class);
        assertThatThrownBy(() -> validator.check(withCase(defendant(true, OFFENCE), defendant(false, OFFENCE))))
                .isInstanceOf(InvalidDraftException.class);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("nullItems")
    void check_nullItemAtEachLevel_should_throwInvalidNotNpe(final String level, final DraftContent draft) {
        assertThatThrownBy(() -> validator.check(draft))
                .isInstanceOf(InvalidDraftException.class);
    }

    static Stream<Arguments> nullItems() {
        final ResultDefendant nullOffence = ResultDefendant.builder().defendantId(UUID.randomUUID())
                .selected(true).offences(nullItem()).build();
        return Stream.of(
                Arguments.of("case", DraftContent.builder().cases(nullItem()).build()),
                Arguments.of("defendant", DraftContent.builder().cases(List.of(ResultCase.builder()
                        .caseId(UUID.randomUUID()).defendants(nullItem()).build())).build()),
                Arguments.of("case offence", withCase(nullOffence)),
                Arguments.of("application", DraftContent.builder().applications(nullItem()).build()),
                Arguments.of("application offence", withApplication(ResultApplication.builder()
                        .applicationId(UUID.randomUUID()).offences(nullItem()).build())),
                Arguments.of("linked case ID", withApplication(ResultApplication.builder()
                        .applicationId(UUID.randomUUID()).linkedCaseIds(nullItem()).build())));
    }

    @Test
    void check_everyStoredTextWithoutNul_should_pass() {
        assertThatCode(() -> validator.check(full())).doesNotThrowAnyException();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("nulCharacters")
    void check_nulCharacterInAStoredText_should_throwInvalidNamingTheFieldNotTheValue(
            final String field, final Consumer<DraftContent> withNul) {
        final DraftContent draft = full();
        withNul.accept(draft);

        assertThatThrownBy(() -> validator.check(draft))
                .isInstanceOf(InvalidDraftException.class)
                .hasMessage("NUL character in " + field);
    }

    static Stream<Arguments> nulCharacters() {
        final String nul = "SYNTH\u0000TEXT";
        return Stream.of(
                Arguments.of("reasonForUse", (Consumer<DraftContent>) d -> d.setReasonForUse(nul)),
                Arguments.of("announcedTime", (Consumer<DraftContent>) d -> d.setAnnouncedTime("1\u0000")),
                Arguments.of("offence number", (Consumer<DraftContent>) d -> caseOffence(d).setNumber(nul)),
                Arguments.of("offence title", (Consumer<DraftContent>) d -> caseOffence(d).setTitle(nul)),
                Arguments.of("offence wording", (Consumer<DraftContent>) d -> caseOffence(d).setWording(nul)),
                Arguments.of("offence text", (Consumer<DraftContent>) d -> caseOffence(d).setText(nul)),
                Arguments.of("application title",
                        (Consumer<DraftContent>) d -> d.getApplications().getFirst().setTitle(nul)),
                Arguments.of("application text",
                        (Consumer<DraftContent>) d -> d.getApplications().getFirst().setText(nul)),
                Arguments.of("offence text", (Consumer<DraftContent>) d ->
                        d.getApplications().getFirst().getOffences().getFirst().setText(nul)));
    }

    private static ResultOffence caseOffence(final DraftContent draft) {
        return draft.getCases().getFirst().getDefendants().getFirst().getOffences().getFirst();
    }

    /** A valid tree with every stored text set: one case offence and one application with an offence. */
    private static DraftContent full() {
        return DraftContent.builder().reasonForUse("TESTING").announcedTime("10:45")
                .cases(List.of(ResultCase.builder().caseId(UUID.randomUUID())
                        .defendants(List.of(ResultDefendant.builder().defendantId(UUID.randomUUID())
                                .selected(true).offences(List.of(storedTexts())).build()))
                        .build()))
                .applications(List.of(ResultApplication.builder().applicationId(UUID.randomUUID())
                        .title("SYNTH-TITLE").text("SYNTH-TEXT").offences(List.of(storedTexts())).build()))
                .build();
    }

    private static ResultOffence storedTexts() {
        return ResultOffence.builder().offenceId(UUID.randomUUID()).number("1").title("SYNTH-TITLE")
                .wording("SYNTH-WORDING").text("SYNTH-TEXT").build();
    }

    private static <T> List<T> nullItem() {
        return Collections.singletonList(null);
    }

    private static DraftContent withApplication(final ResultApplication application) {
        return DraftContent.builder().applications(List.of(application)).build();
    }

    private static DraftContent withCase(final ResultDefendant... defendants) {
        return DraftContent.builder().cases(List.of(ResultCase.builder().caseId(UUID.randomUUID())
                .defendants(List.of(defendants)).build())).build();
    }

    private static ResultDefendant defendant(final boolean selected, final ResultOffence... offences) {
        return ResultDefendant.builder().defendantId(UUID.randomUUID()).selected(selected)
                .offences(List.of(offences)).build();
    }
}
