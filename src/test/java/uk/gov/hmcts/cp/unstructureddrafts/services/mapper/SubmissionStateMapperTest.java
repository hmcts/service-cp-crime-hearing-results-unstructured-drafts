package uk.gov.hmcts.cp.unstructureddrafts.services.mapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mapstruct.factory.Mappers;
import uk.gov.hmcts.cp.unstructureddrafts.domain.EmailStatus;
import uk.gov.hmcts.cp.unstructureddrafts.domain.Submission;
import uk.gov.hmcts.cp.unstructureddrafts.domain.SubmissionEmail;
import uk.gov.hmcts.cp.unstructureddrafts.domain.SubmissionPriority;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.ContentCase;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.ContentDefendant;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.SubmissionContent;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.NotificationStatus;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.Priority;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ResultDefendant;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.Rules;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.VersionSummary;
import uk.gov.hmcts.cp.unstructureddrafts.services.DayState;

class SubmissionStateMapperTest {

    private static final SubmissionContent EMPTY = new SubmissionContent(1, null, List.of(), List.of());
    private static final SubmissionContent ONE_CASE = new SubmissionContent(1, null,
            List.of(new ContentCase(UUID.randomUUID(), List.of())), List.of());
    private static final Instant SENT_AT = Instant.parse("2026-12-01T11:00:00Z");
    private static final Instant FAILED_AT = Instant.parse("2026-12-01T11:01:00Z");

    private final SubmissionStateMapper mapper = Mappers.getMapper(SubmissionStateMapper.class);

    /** Design 10: the rules for each state, the hearing sitting or not, an empty tree and a version being sent. */
    @ParameterizedTest
    @CsvSource({
        // status,    daySits, magistrates, treeEmpty, sending, canEdit, canUpdate, canSubmit
        "NOT_STARTED, true,    true,        true,      false,   true,    false,     false",
        "NOT_STARTED, false,   true,        true,      false,   false,   false,     false",
        "NOT_STARTED, true,    false,       true,      false,   false,   false,     false",
        "DRAFT,       true,    true,        false,     false,   true,    false,     true",
        "DRAFT,       true,    false,       false,     false,   true,    false,     true",
        "DRAFT,       true,    true,        true,      false,   true,    false,     false",
        "DRAFT,       true,    true,        false,     true,    true,    false,     false",
        "DRAFT,       false,   true,        false,     false,   false,   false,     false",
        "SUBMITTED,   true,    true,        false,     false,   false,   true,      false",
        "SUBMITTED,   false,   true,        false,     false,   false,   false,     false"})
    void rules_eachState_should_followDesignTable(final String status, final boolean daySits,
                                                   final boolean magistrates, final boolean treeEmpty,
                                                   final boolean sending, final boolean canEdit,
                                                   final boolean canUpdate, final boolean canSubmit) {
        final Optional<Submission> latest = "NOT_STARTED".equals(status) ? Optional.empty()
                : Optional.of(new Submission());
        final DayState day = new DayState("DRAFT".equals(status) ? Optional.of(new Submission()) : Optional.empty(),
                "DRAFT".equals(status) && !sending ? Optional.empty() : latest,
                sending ? Optional.of(email(EmailStatus.SENDING)) : Optional.empty(), null);

        final Rules rules = mapper.toRules(day, treeEmpty ? EMPTY : ONE_CASE, magistrates, daySits);

        assertThat(rules).isEqualTo(new Rules(canEdit, canUpdate, canSubmit));
    }

    @Test
    void rules_treeWithoutLists_should_beEmpty() {
        final DayState draftDay = new DayState(Optional.of(new Submission()), Optional.empty(), Optional.empty(), null);

        final Rules rules = mapper.toRules(draftDay, new SubmissionContent(1, null, null, null), true, true);

        assertThat(rules.getCanSubmit()).isFalse();
    }

    @Test
    void version_sent_should_carrySentAtOnly() {
        final VersionSummary summary = mapper.toVersionSummary(latest(), email(EmailStatus.SENT));

        assertThat(summary.getVersion()).isEqualTo(2);
        assertThat(summary.getPriority()).isEqualTo(Priority.URGENT);
        assertThat(summary.getNotificationStatus()).isEqualTo(NotificationStatus.SENT);
        assertThat(summary.getSentAt()).isEqualTo(SENT_AT);
        assertThat(summary.getFailedAt()).isNull();
    }

    @Test
    void version_failed_should_carryFailedAtOnly() {
        final VersionSummary summary = mapper.toVersionSummary(latest(), email(EmailStatus.FAILED_TO_SEND));

        assertThat(summary.getFailedAt()).isEqualTo(FAILED_AT);
        assertThat(summary.getSentAt()).isNull();
    }

    @Test
    void version_withoutEmailRow_should_haveNoNotificationStatus() {
        final VersionSummary summary = mapper.toVersionSummary(latest(), null);

        assertThat(summary.getNotificationStatus()).isNull();
        assertThat(summary.getSentAt()).isNull();
    }

    @Test
    void defendant_theHearingDoesNotName_should_haveNoName() {
        final ResultDefendant defendant = mapper.toDefendant(
                new ContentDefendant(UUID.randomUUID(), false, null), null);

        assertThat(defendant.getName()).isNull();
        assertThat(defendant.getSelected()).isFalse();
        assertThat(defendant.getOffences()).isEmpty();
    }

    private static Submission latest() {
        final Submission latest = new Submission();
        latest.setSubmissionVersion(2);
        latest.setPriority(SubmissionPriority.URGENT);
        return latest;
    }

    private static SubmissionEmail email(final EmailStatus status) {
        final SubmissionEmail email = mock(SubmissionEmail.class);
        when(email.getEmailStatus()).thenReturn(status);
        when(email.getSentAt()).thenReturn(SENT_AT);
        when(email.getFailedAt()).thenReturn(FAILED_AT);
        return email;
    }
}
