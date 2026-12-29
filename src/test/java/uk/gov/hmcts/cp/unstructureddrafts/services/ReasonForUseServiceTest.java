package uk.gov.hmcts.cp.unstructureddrafts.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.RuleError;

class ReasonForUseServiceTest {

    private final ReasonForUseService service = new ReasonForUseService();

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   "})
    void check_missingOrBlankReason_should_failReasonRequired(final String reasonForUse) {
        assertThat(service.check(reasonForUse).error()).contains(
                new RuleError("REASON_REQUIRED", "reasonForUse", "Select a reason for use"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"TESTING", "ANY_CODE"})
    void check_anyNonBlankReason_should_beAcceptedWithoutWording(final String reasonForUse) {
        assertThat(service.check(reasonForUse)).isEqualTo(new ReasonForUseService.Result(Optional.empty(), null));
    }
}
