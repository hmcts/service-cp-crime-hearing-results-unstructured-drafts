package uk.gov.hmcts.cp.unstructureddrafts.services;

import static org.assertj.core.api.Assertions.assertThat;
import static uk.gov.hmcts.cp.unstructureddrafts.support.HearingFixture.DAY;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingSnapshot;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.DraftContent;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ResultApplication;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ResultCase;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ResultDefendant;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ResultOffence;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.RuleError;

class DraftRulesValidatorTest {

    private static final String TOO_LONG = "x".repeat(DraftRulesValidator.MAX_TEXT + 1);
    private static final String LONGEST = "x".repeat(DraftRulesValidator.MAX_TEXT);

    private final DraftRulesValidator validator = new DraftRulesValidator();

    @Test
    void errors_hearingNotFoundOrDayNotSitting_should_answerHearingDayNotFound() {
        assertThat(codes(validator.errors(DraftContent.builder().build(), Optional.empty(), DAY, true)))
                .containsExactly("HEARING_DAY_NOT_FOUND");
        assertThat(codes(validator.errors(DraftContent.builder().build(), Optional.of(hearing(true)),
                LocalDate.of(2026, 12, 1), false))).containsExactly("HEARING_DAY_NOT_FOUND");
    }

    @Test
    void errors_notMagistrates_should_failOnTheFirstSaveOnly() {
        assertThat(codes(validator.errors(DraftContent.builder().build(), Optional.of(hearing(false)), DAY, true)))
                .containsExactly("NOT_MAGISTRATES_HEARING");
        assertThat(validator.errors(DraftContent.builder().build(), Optional.of(hearing(false)), DAY, false))
                .isEmpty();
    }

    @Test
    void errors_textsOverTheLimit_should_nameEachFieldAsSent() {
        final DraftContent draft = DraftContent.builder()
                .cases(List.of(ResultCase.builder().defendants(List.of(ResultDefendant.builder()
                        .offences(List.of(offence(LONGEST), offence(TOO_LONG))).build())).build()))
                .applications(List.of(ResultApplication.builder().text(TOO_LONG)
                        .offences(List.of(offence(null), offence(TOO_LONG))).build()))
                .build();

        assertThat(validator.errors(draft, Optional.of(hearing(true)), DAY, true))
                .extracting(RuleError::getField)
                .containsExactly("cases[0].defendants[0].offences[1].text", "applications[0].text",
                        "applications[0].offences[1].text");
    }

    private static HearingSnapshot hearing(final boolean magistrates) {
        return new HearingSnapshot(UUID.randomUUID(), magistrates,
                Map.of(DAY, new HearingSnapshot.DayLocation(UUID.randomUUID(), UUID.randomUUID())),
                Map.of(), Map.of(), Map.of());
    }

    private static ResultOffence offence(final String text) {
        return ResultOffence.builder().offenceId(UUID.randomUUID()).text(text).build();
    }

    private static List<String> codes(final List<RuleError> errors) {
        return errors.stream().map(RuleError::getCode).toList();
    }
}
