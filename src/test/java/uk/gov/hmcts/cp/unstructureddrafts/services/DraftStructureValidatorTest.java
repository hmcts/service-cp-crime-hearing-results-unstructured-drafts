package uk.gov.hmcts.cp.unstructureddrafts.services;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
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

    private static DraftContent withCase(final ResultDefendant... defendants) {
        return DraftContent.builder().cases(List.of(ResultCase.builder().caseId(UUID.randomUUID())
                .defendants(List.of(defendants)).build())).build();
    }

    private static ResultDefendant defendant(final boolean selected, final ResultOffence... offences) {
        return ResultDefendant.builder().defendantId(UUID.randomUUID()).selected(selected)
                .offences(List.of(offences)).build();
    }
}
