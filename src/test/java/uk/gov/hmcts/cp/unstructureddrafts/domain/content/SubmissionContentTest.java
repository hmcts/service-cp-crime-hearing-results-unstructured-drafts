package uk.gov.hmcts.cp.unstructureddrafts.domain.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * TS-211 (NFR-001): the content records print IDs only, never result text, titles or wording.
 */
class SubmissionContentTest {

    private static final UUID CASE_ID = UUID.fromString("c0010000-0000-4000-8000-000000000011");
    private static final UUID DEFENDANT_ID = UUID.fromString("d0010000-0000-4000-8000-000000000021");
    private static final UUID OFFENCE_ID = UUID.fromString("0ff00000-0000-4000-8000-000000000031");
    private static final UUID APPLICATION_ID = UUID.fromString("a0010000-0000-4000-8000-000000000041");
    private static final UUID SUBJECT_ID = UUID.fromString("d0010000-0000-4000-8000-000000000022");

    @Test
    void print_contentWithText_should_showIdsOnly() {
        final ContentOffence offence = new ContentOffence(OFFENCE_ID, "SYNTH-NUMBER", "SYNTH-TITLE-1",
                "SYNTH-WORDING-1", "SYNTH-TEXT-1");
        final ContentDefendant defendant = new ContentDefendant(DEFENDANT_ID, true, List.of(offence));
        final ContentCase contentCase = new ContentCase(CASE_ID, List.of(defendant));
        final ContentApplication application = new ContentApplication(APPLICATION_ID, "SYNTH-TITLE-A",
                SUBJECT_ID, List.of(CASE_ID), "SYNTH-TEXT-A", List.of(offence));
        final SubmissionContent content = new SubmissionContent(SubmissionContent.SCHEMA_VERSION, "SYNTH-TIME",
                List.of(contentCase), List.of(application));

        for (final Object record : List.of(offence, defendant, contentCase, application, content)) {
            assertThat(record.toString()).doesNotContain("SYNTH-");
        }
        assertThat(content.toString()).contains(CASE_ID.toString(), DEFENDANT_ID.toString(), OFFENCE_ID.toString(),
                APPLICATION_ID.toString(), SUBJECT_ID.toString(), "schemaVersion=1");
    }

    @Test
    void print_contentWithoutLists_should_showIds() {
        final SubmissionContent content = new SubmissionContent(1, null, null, null);

        assertThat(content.toString()).contains("schemaVersion=1");
        assertThat(new ContentDefendant(DEFENDANT_ID, false, null).toString()).contains(DEFENDANT_ID.toString());
        assertThat(new ContentCase(CASE_ID, null).toString()).contains(CASE_ID.toString());
        assertThat(new ContentApplication(APPLICATION_ID, null, null, null, null, null).toString())
                .contains(APPLICATION_ID.toString());
    }
}
