package uk.gov.hmcts.cp.unstructureddrafts.services;

import java.util.List;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.cp.unstructureddrafts.exception.InvalidDraftException;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.DraftContent;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ResultCase;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ResultDefendant;

/**
 * The structure rules the generated model does not enforce (FR-029, design 11.1), on the tree as
 * sent: 400 {@code INVALID_REQUEST} before any dependency is called.
 */
@Component
public class DraftStructureValidator {

    /**
     * Checks the tree.
     *
     * @param draft the request
     * @throws InvalidDraftException when a rule is broken
     */
    public void check(final DraftContent draft) {
        if (listOf(draft.getCases()).isEmpty() && listOf(draft.getApplications()).isEmpty()) {
            throw new InvalidDraftException("no case or application");
        }
        for (final ResultCase resultCase : listOf(draft.getCases())) {
            final List<ResultDefendant> defendants = listOf(resultCase.getDefendants());
            if (defendants.stream().noneMatch(DraftStructureValidator::selected)) {
                throw new InvalidDraftException("case without a selected defendant");
            }
            for (final ResultDefendant defendant : defendants) {
                if (selected(defendant) == listOf(defendant.getOffences()).isEmpty()) {
                    throw new InvalidDraftException("selected defendant needs offences, unselected none");
                }
            }
        }
    }

    private static boolean selected(final ResultDefendant defendant) {
        return Boolean.TRUE.equals(defendant.getSelected());
    }

    private static <T> List<T> listOf(final List<T> list) {
        return list == null ? List.of() : list;
    }
}
