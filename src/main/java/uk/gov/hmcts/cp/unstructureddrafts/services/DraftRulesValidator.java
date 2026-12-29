package uk.gov.hmcts.cp.unstructureddrafts.services;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingSnapshot;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.DraftContent;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ResultApplication;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ResultCase;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ResultDefendant;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ResultOffence;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.RuleError;

/**
 * The business rules of a save, collected so one 422 {@code RULES_FAILED} lists them all (FR-030 to
 * FR-034, design 11.2). The reason for use is checked by {@link ReasonForUseService}. Messages are
 * fixed; no request value is echoed.
 */
@Component
public class DraftRulesValidator {

    /** The most characters a result text may hold, counted with {@code String.length()} (ADR-009). */
    public static final int MAX_TEXT = 10_000;

    private static final RuleError DAY_NOT_FOUND =
            new RuleError("HEARING_DAY_NOT_FOUND", null, "The hearing does not sit on this day");
    private static final RuleError NOT_MAGISTRATES =
            new RuleError("NOT_MAGISTRATES_HEARING", null, "This is not a magistrates' court hearing");

    /**
     * Collects the rules the request breaks.
     *
     * @param draft the request, as sent
     * @param hearing what the hearing holds, or empty when hearing does not know it
     * @param hearingDay the sitting day
     * @param firstSave whether nothing is stored for the day yet
     * @return the errors, in order; empty when none
     */
    public List<RuleError> errors(final DraftContent draft, final Optional<HearingSnapshot> hearing,
                                  final LocalDate hearingDay, final boolean firstSave) {
        final List<RuleError> errors = new ArrayList<>();
        if (hearing.map(found -> !found.sittingDays().containsKey(hearingDay)).orElse(true)) {
            errors.add(DAY_NOT_FOUND);
        }
        if (firstSave && hearing.map(found -> !found.magistrates()).orElse(false)) {
            errors.add(NOT_MAGISTRATES);
        }
        final List<ResultCase> cases = listOf(draft.getCases());
        for (int c = 0; c < cases.size(); c++) {
            final List<ResultDefendant> defendants = listOf(cases.get(c).getDefendants());
            for (int d = 0; d < defendants.size(); d++) {
                offenceTexts(listOf(defendants.get(d).getOffences()),
                        "cases[" + c + "].defendants[" + d + "].offences[", errors);
            }
        }
        final List<ResultApplication> applications = listOf(draft.getApplications());
        for (int a = 0; a < applications.size(); a++) {
            text(applications.get(a).getText(), "applications[" + a + "].text", errors);
            offenceTexts(listOf(applications.get(a).getOffences()), "applications[" + a + "].offences[", errors);
        }
        return errors;
    }

    private static void offenceTexts(final List<ResultOffence> offences, final String path,
                                     final List<RuleError> errors) {
        for (int o = 0; o < offences.size(); o++) {
            text(offences.get(o).getText(), path + o + "].text", errors);
        }
    }

    private static void text(final String text, final String field, final List<RuleError> errors) {
        if (text != null && text.length() > MAX_TEXT) {
            errors.add(new RuleError("TEXT_TOO_LONG", field, "Result must be 10,000 characters or fewer"));
        }
    }

    private static <T> List<T> listOf(final List<T> list) {
        return list == null ? List.of() : list;
    }
}
