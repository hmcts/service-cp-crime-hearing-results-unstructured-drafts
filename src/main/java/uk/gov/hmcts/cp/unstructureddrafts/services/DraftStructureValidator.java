package uk.gov.hmcts.cp.unstructureddrafts.services;

import static uk.gov.hmcts.cp.unstructureddrafts.util.Lists.orEmpty;

import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.cp.unstructureddrafts.exception.InvalidDraftException;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.DraftContent;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ResultApplication;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ResultCase;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ResultDefendant;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ResultOffence;

/**
 * The structure rules the generated model does not enforce (FR-029, design 11.1), on the tree as
 * sent: 400 {@code INVALID_REQUEST} before any dependency is called. {@code @Valid} does not look
 * for null items in a list ({@code "cases": [null]} is valid JSON), so every list is checked here
 * before its items are read.
 */
@Component
public class DraftStructureValidator {

    private static final char NUL = '\u0000';
    private static final String DEFENDANT = "defendant";
    private static final String OFFENCE = "offence";

    /**
     * Checks the tree.
     *
     * @param draft the request
     * @throws InvalidDraftException when a rule is broken
     */
    public void check(final DraftContent draft) {
        final List<ResultCase> cases = items(draft.getCases(), "case");
        final List<ResultApplication> applications = items(draft.getApplications(), "application");
        if (cases.isEmpty() && applications.isEmpty()) {
            throw new InvalidDraftException("no case or application");
        }
        for (final ResultCase resultCase : cases) {
            final List<ResultDefendant> defendants = items(resultCase.getDefendants(), DEFENDANT);
            if (defendants.stream().noneMatch(DraftStructureValidator::selected)) {
                throw new InvalidDraftException("case without a selected defendant");
            }
            for (final ResultDefendant defendant : defendants) {
                if (selected(defendant) == items(defendant.getOffences(), OFFENCE).isEmpty()) {
                    throw new InvalidDraftException("selected defendant needs offences, unselected none");
                }
            }
        }
        for (final ResultApplication application : applications) {
            items(application.getOffences(), OFFENCE);
            items(application.getLinkedCaseIds(), "linked case ID");
        }
        storableText(draft, cases, applications);
    }

    /**
     * Postgres refuses U+0000 in {@code jsonb} and in text columns, so a stored value holding it is
     * refused here (400) rather than failing the write (500). It is not stripped: values are stored
     * as sent.
     */
    private static void storableText(final DraftContent draft, final List<ResultCase> cases,
                                     final List<ResultApplication> applications) {
        storable(draft.getReasonForUse(), "reasonForUse");
        storable(draft.getAnnouncedTime(), "announcedTime");
        for (final ResultCase resultCase : cases) {
            for (final ResultDefendant defendant : items(resultCase.getDefendants(), DEFENDANT)) {
                items(defendant.getOffences(), OFFENCE).forEach(DraftStructureValidator::storable);
            }
        }
        for (final ResultApplication application : applications) {
            storable(application.getTitle(), "application title");
            storable(application.getText(), "application text");
            items(application.getOffences(), OFFENCE).forEach(DraftStructureValidator::storable);
        }
    }

    private static void storable(final ResultOffence offence) {
        storable(offence.getNumber(), "offence number");
        storable(offence.getTitle(), "offence title");
        storable(offence.getWording(), "offence wording");
        storable(offence.getText(), "offence text");
    }

    private static void storable(final String value, final String field) {
        if (value != null && value.indexOf(NUL) >= 0) {
            throw new InvalidDraftException("NUL character in " + field);
        }
    }

    private static boolean selected(final ResultDefendant defendant) {
        return Boolean.TRUE.equals(defendant.getSelected());
    }

    /**
     * A list as sent: empty when absent, refused when it holds a null item.
     */
    private static <T> List<T> items(final List<T> list, final String item) {
        final List<T> items = orEmpty(list);
        if (items.stream().anyMatch(Objects::isNull)) {
            throw new InvalidDraftException("null " + item);
        }
        return items;
    }
}
