package uk.gov.hmcts.cp.unstructureddrafts.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import uk.gov.hmcts.cp.unstructureddrafts.domain.SubmissionPriority;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.ContentCase;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.SubmissionContent;
import uk.gov.hmcts.cp.unstructureddrafts.services.SubmissionWriter.DraftOrigin;
import uk.gov.hmcts.cp.unstructureddrafts.services.SubmissionWriter.DraftValues;

/**
 * NFR-001: the values a save writes print IDs and codes only, never the reason wording or text;
 * ADR-010: a first save starts a new submission at row version 1.
 */
class DraftValuesTest {

    private static final UUID CASE_ID = UUID.fromString("c0010000-0000-4000-8000-000000000011");
    private static final UUID USER = UUID.fromString("11111111-1111-4111-8111-111111111111");

    @Test
    void print_draftValues_should_leaveOutReasonWordingAndText() {
        final SubmissionContent content = new SubmissionContent(1, "SYNTH-TIME",
                List.of(new ContentCase(CASE_ID, List.of())), List.of());
        final DraftValues values = new DraftValues(content, SubmissionPriority.URGENT, LocalTime.of(10, 45),
                "SYNTH_CODE", "SYNTH-REASON-TEXT", UUID.randomUUID(), UUID.randomUUID(), USER);

        assertThat(values.toString()).contains(CASE_ID.toString(), USER.toString(), "SYNTH_CODE", "URGENT")
                .doesNotContain("SYNTH-REASON-TEXT", "SYNTH-TIME");
    }

    @Test
    void firstSave_origin_should_startANewSubmissionAtRowVersionOne() {
        final DraftOrigin first = DraftOrigin.firstSave();

        assertThat(first.rowVersion()).isEqualTo(1);
        assertThat(first.basedOnId()).isNull();
        assertThat(first.submissionId()).isNotNull().isNotEqualTo(DraftOrigin.firstSave().submissionId());
    }
}
