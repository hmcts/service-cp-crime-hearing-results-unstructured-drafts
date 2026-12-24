package uk.gov.hmcts.cp.unstructureddrafts.services.mapper;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.mapstruct.Mapper;
import org.mapstruct.ReportingPolicy;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingSnapshot;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingSnapshot.DefendantView;
import uk.gov.hmcts.cp.unstructureddrafts.domain.EmailStatus;
import uk.gov.hmcts.cp.unstructureddrafts.domain.Submission;
import uk.gov.hmcts.cp.unstructureddrafts.domain.SubmissionEmail;
import uk.gov.hmcts.cp.unstructureddrafts.domain.SubmissionPriority;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.ContentApplication;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.ContentCase;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.ContentDefendant;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.ContentOffence;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.SubmissionContent;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.Draft;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.NotificationStatus;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.Priority;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ResultApplication;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ResultCase;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ResultDefendant;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.ResultOffence;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.Rules;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.SubmissionState;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.SubmissionStatus;
import uk.gov.hmcts.cp.unstructureddrafts.openapi.model.VersionSummary;
import uk.gov.hmcts.cp.unstructureddrafts.services.DayState;

/**
 * Builds the contract's {@link SubmissionState} (design 10, ADR-002), as CDKS's MapStruct mappers:
 * field-for-field mappings are generated, the rest are default methods. Case URNs and defendant
 * names come from the hearing, never from the stored tree (ADR-006). Fields without a value stay
 * {@code null} and are left out of the JSON (AC-048).
 */
@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface SubmissionStateMapper {

    /**
     * The day's state.
     *
     * @param hearingId the hearing
     * @param hearingDay the sitting day
     * @param day what is stored for the day
     * @param content the current row's tree, already checked against the hearing (empty when nothing is stored)
     * @param hearing what the hearing holds
     * @return the state
     */
    default SubmissionState toState(final UUID hearingId, final LocalDate hearingDay, final DayState day,
                                    final SubmissionContent content, final HearingSnapshot hearing) {
        final Optional<Submission> row = day.currentRow();
        return SubmissionState.builder()
                .hearingId(hearingId)
                .hearingDay(hearingDay)
                .submissionId(row.map(Submission::getSubmissionId).orElse(null))
                .submissionStatus(day.status())
                .draft(row.map(current -> toDraft(day, current, content, hearing)).orElseGet(SubmissionStateMapper::emptyDraft))
                .latestVersion(day.latestSubmitted()
                        .map(latest -> toVersionSummary(latest, day.latestEmail().orElse(null)))
                        .orElse(null))
                .rules(toRules(day, content, hearing.magistrates(), hearing.sittingDays().containsKey(hearingDay)))
                .build();
    }

    /**
     * The draft block of a DRAFT day, or of a SUBMITTED day from its latest version.
     *
     * @param day what is stored for the day
     * @param row the draft, or the latest version
     * @param content the row's checked tree
     * @param hearing what the hearing holds
     * @return the draft block
     */
    default Draft toDraft(final DayState day, final Submission row, final SubmissionContent content,
                          final HearingSnapshot hearing) {
        final boolean isDraft = day.draft().isPresent();
        return Draft.builder()
                .draftVersion(row.getRowVersion())
                .basedOnVersion(isDraft ? day.basedOnVersion() : row.getSubmissionVersion())
                .hasUnsubmittedChanges(isDraft)
                .updatedBy(row.getUpdatedBy())
                .updatedAt(row.getUpdatedAt())
                .reasonForUse(row.getReasonForUse())
                .priority(toPriority(row.getPriority()))
                .announcedTime(content.announcedTime())
                .cases(listOf(content.cases()).stream().map(contentCase -> toCase(contentCase, hearing)).toList())
                .applications(toApplications(listOf(content.applications())))
                .build();
    }

    /**
     * A case, with its URN and defendant names from the hearing.
     *
     * @param contentCase the stored case
     * @param hearing what the hearing holds
     * @return the case
     */
    default ResultCase toCase(final ContentCase contentCase, final HearingSnapshot hearing) {
        final Map<UUID, DefendantView> defendants = hearing.cases().getOrDefault(contentCase.caseId(), Map.of());
        return ResultCase.builder()
                .caseId(contentCase.caseId())
                .caseUrn(hearing.caseUrns().get(contentCase.caseId()))
                .defendants(listOf(contentCase.defendants()).stream()
                        .map(defendant -> toDefendant(defendant, defendants.get(defendant.defendantId())))
                        .toList())
                .build();
    }

    /**
     * A defendant, with its name from the hearing.
     *
     * @param defendant the stored defendant
     * @param view what the hearing holds for it, or {@code null}
     * @return the defendant
     */
    default ResultDefendant toDefendant(final ContentDefendant defendant, final DefendantView view) {
        return ResultDefendant.builder()
                .defendantId(defendant.defendantId())
                .name(view == null ? null : view.displayName())
                .selected(defendant.selected())
                .offences(toOffences(listOf(defendant.offences())))
                .build();
    }

    /**
     * What the user may do (design 10, ADR-002).
     *
     * @param day what is stored for the day
     * @param content the current row's checked tree
     * @param magistrates whether the hearing is a Magistrates' hearing
     * @param daySits whether the hearing sits on the day
     * @return the rules
     */
    default Rules toRules(final DayState day, final SubmissionContent content, final boolean magistrates,
                          final boolean daySits) {
        final SubmissionStatus status = day.status();
        final boolean treeEmpty = listOf(content.cases()).isEmpty() && listOf(content.applications()).isEmpty();
        final boolean sending = day.latestEmail().map(email -> email.getEmailStatus() == EmailStatus.SENDING)
                .orElse(false);
        return Rules.builder()
                .canEdit(status == SubmissionStatus.NOT_STARTED ? daySits && magistrates
                        : status == SubmissionStatus.DRAFT && daySits)
                .canUpdate(status == SubmissionStatus.SUBMITTED && daySits)
                .canSubmit(status == SubmissionStatus.DRAFT && daySits && !treeEmpty && !sending)
                .build();
    }

    /**
     * The latest version's summary; {@code sentAt} only when sent, {@code failedAt} only when it failed.
     *
     * @param latest the latest submitted row
     * @param email its email row, or {@code null}
     * @return the summary
     */
    default VersionSummary toVersionSummary(final Submission latest, final SubmissionEmail email) {
        final EmailStatus status = email == null ? null : email.getEmailStatus();
        return VersionSummary.builder()
                .version(latest.getSubmissionVersion())
                .submittedBy(latest.getSubmittedBy())
                .submittedAt(latest.getSubmittedAt())
                .reasonForUse(latest.getReasonForUse())
                .reasonForUseText(latest.getReasonForUseText())
                .priority(toPriority(latest.getPriority()))
                .notificationStatus(toNotificationStatus(status))
                .sentAt(status == EmailStatus.SENT ? email.getSentAt() : null)
                .failedAt(status == EmailStatus.FAILED_TO_SEND ? email.getFailedAt() : null)
                .build();
    }

    /**
     * Applications as stored (generated).
     *
     * @param applications the stored applications
     * @return the applications
     */
    List<ResultApplication> toApplications(List<ContentApplication> applications);

    /**
     * Offences as stored (generated).
     *
     * @param offences the stored offences
     * @return the offences
     */
    List<ResultOffence> toOffences(List<ContentOffence> offences);

    /**
     * Priority by name (generated).
     *
     * @param priority the stored priority
     * @return the contract's priority
     */
    Priority toPriority(SubmissionPriority priority);

    /**
     * Email status by name (generated).
     *
     * @param status the stored status
     * @return the contract's status
     */
    NotificationStatus toNotificationStatus(EmailStatus status);

    /**
     * The draft of a day with nothing saved: version 0 and an empty tree, nothing else.
     *
     * @return the draft block
     */
    private static Draft emptyDraft() {
        return Draft.builder().draftVersion(0).hasUnsubmittedChanges(false).cases(List.of()).applications(List.of())
                .build();
    }

    private static <T> List<T> listOf(final List<T> list) {
        return list == null ? List.of() : list;
    }
}
