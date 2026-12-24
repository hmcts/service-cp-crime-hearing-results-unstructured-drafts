package uk.gov.hmcts.cp.unstructureddrafts.services;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.HearingClient;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingSnapshot;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingSnapshot.ApplicationView;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingSnapshot.DefendantView;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.ContentApplication;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.ContentCase;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.ContentDefendant;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.ContentOffence;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.SubmissionContent;

/**
 * The hearing check (LLD 4.2, design 9, ADR-006): reads the hearing as the user, then removes from a
 * draft tree anything the hearing does not hold. The caller reads the hearing first ({@link #hearing}),
 * so a refused or missing hearing stops the request before the database is read, then checks the
 * tree ({@link #check}): on load the stored draft, on save the tree the UI sent. The tree must be the hearing's or a subset of it;
 * whatever the hearing holds beyond the tree is fine and is never added. Nothing is refused: what
 * is not in the hearing is removed and logged. The same check runs on load (stored tree) and save
 * (the tree the UI sent), so a load after a save shows exactly what the save stored.
 *
 * <p>Order is kept: items are removed from lists, never reordered. Logs carry IDs and codes only,
 * never text, names or URNs (NFR-001).</p>
 */
@Slf4j
@Service
public class HearingCheckService {

    public static final String REMOVALS_COUNTER = "unstructured_drafts.hearing_check.removals";

    private final HearingClient hearingClient;
    private final MeterRegistry meterRegistry;

    /**
     * Creates the service.
     *
     * @param hearingClient reads the hearing
     * @param meterRegistry counts removals
     */
    public HearingCheckService(final HearingClient hearingClient, final MeterRegistry meterRegistry) {
        this.hearingClient = hearingClient;
        this.meterRegistry = meterRegistry;
    }

    /**
     * Reads the hearing as the user: the one hearing call of a load or a save (FR-020).
     *
     * @param hearingId the hearing
     * @param userId the caller, whom hearing is called as
     * @return what the hearing holds, or empty when hearing does not know the hearing (the caller
     *         answers: load 502, save 422)
     */
    public Optional<HearingSnapshot> hearing(final UUID hearingId, final String userId) {
        return hearingClient.getHearing(hearingId, userId);
    }

    /**
     * Checks a tree against the hearing read by {@link #hearing}; makes no call and writes nothing.
     *
     * @param hearing what the hearing holds
     * @param hearingDay the sitting day (for the logs)
     * @param content the tree to check: the stored draft on load, the UI's tree on save
     * @param operation load or save (for the logs and the counter)
     * @return the checked tree and what was removed
     */
    public Result check(final HearingSnapshot hearing, final LocalDate hearingDay, final SubmissionContent content,
                        final Operation operation) {
        return new Check(hearing, hearingDay, operation).run(content);
    }

    /**
     * Why a check runs.
     */
    public enum Operation {
        /** Loading the tab: the stored tree. */
        LOAD,
        /** Saving the draft: the tree the UI sent. */
        SAVE
    }

    /**
     * What was removed or changed.
     */
    public enum Kind {
        /** A case, with everything under it. */
        CASE,
        /** A defendant, with its offences. */
        DEFENDANT,
        /** A selected defendant left with no offences, set to unselected. */
        DEFENDANT_UNSELECTED,
        /** An offence of a defendant. */
        OFFENCE,
        /** An application, with its cloned offences. */
        APPLICATION,
        /** A cloned offence of an application. */
        CLONED_OFFENCE
    }

    /**
     * The outcome of a check.
     *
     * @param content the checked tree, to store (save) or return (load)
     * @param removals how many items were removed or unselected, by kind
     */
    public record Result(SubmissionContent content, Map<Kind, Integer> removals) {
    }

    /** One run of the check, holding what it needs for the logs. */
    private final class Check {

        private final HearingSnapshot hearing;
        private final UUID hearingId;
        private final LocalDate hearingDay;
        private final Operation operation;
        private final Map<Kind, Integer> removals = new EnumMap<>(Kind.class);

        private Check(final HearingSnapshot hearing, final LocalDate hearingDay, final Operation operation) {
            this.hearing = hearing;
            this.hearingId = hearing.hearingId();
            this.hearingDay = hearingDay;
            this.operation = operation;
        }

        private Result run(final SubmissionContent content) {
            final List<ContentCase> cases = new ArrayList<>();
            final Set<UUID> keptCaseIds = new HashSet<>();
            final Set<UUID> selectedMasterDefendantIds = new HashSet<>();
            for (final ContentCase contentCase : listOf(content.cases())) {
                checkCase(contentCase).ifPresent(kept -> {
                    cases.add(kept);
                    keptCaseIds.add(kept.caseId());
                    final Map<UUID, DefendantView> defendants = hearing.cases().get(kept.caseId());
                    for (final ContentDefendant defendant : kept.defendants()) {
                        if (defendant.selected()) {
                            selectedMasterDefendantIds.add(defendants.get(defendant.defendantId()).masterDefendantId());
                        }
                    }
                });
            }

            final List<ContentApplication> applications = new ArrayList<>();
            for (final ContentApplication application : listOf(content.applications())) {
                checkApplication(application, keptCaseIds, selectedMasterDefendantIds).ifPresent(applications::add);
            }

            log.info("Hearing check hearingId={} hearingDay={} operation={} removals={}", hearingId, hearingDay,
                    operation, removals);
            return new Result(
                    new SubmissionContent(content.schemaVersion(), content.announcedTime(), cases, applications),
                    Map.copyOf(removals));
        }

        /** A case the hearing holds, with its defendants checked; removed when none is left selected. */
        private Optional<ContentCase> checkCase(final ContentCase contentCase) {
            final Map<UUID, DefendantView> defendantsInHearing = hearing.cases().get(contentCase.caseId());
            Optional<ContentCase> kept = Optional.empty();
            if (defendantsInHearing == null) {
                removed(Kind.CASE, contentCase.caseId(), "not_in_hearing");
            } else {
                final List<ContentDefendant> defendants = new ArrayList<>();
                for (final ContentDefendant defendant : listOf(contentCase.defendants())) {
                    final DefendantView inHearing = defendantsInHearing.get(defendant.defendantId());
                    if (inHearing == null) {
                        removed(Kind.DEFENDANT, defendant.defendantId(), "not_on_case_in_hearing");
                    } else {
                        defendants.add(checkDefendant(defendant, inHearing));
                    }
                }
                if (defendants.stream().anyMatch(ContentDefendant::selected)) {
                    kept = Optional.of(new ContentCase(contentCase.caseId(), defendants));
                } else {
                    removed(Kind.CASE, contentCase.caseId(), "no_selected_defendant");
                }
            }
            return kept;
        }

        /** A selected defendant keeps the offences the hearing lists for it; with none left it is unselected. */
        private ContentDefendant checkDefendant(final ContentDefendant defendant, final DefendantView inHearing) {
            ContentDefendant checked = defendant;
            if (defendant.selected()) {
                final List<ContentOffence> offences = keepOffences(defendant.offences(), inHearing.offenceIds(),
                        Kind.OFFENCE);
                if (offences.isEmpty()) {
                    removed(Kind.DEFENDANT_UNSELECTED, defendant.defendantId(), "no_offence_in_hearing");
                    checked = new ContentDefendant(defendant.defendantId(), false, List.of());
                } else {
                    checked = new ContentDefendant(defendant.defendantId(), true, offences);
                }
            }
            return checked;
        }

        /**
         * An application stays when the hearing holds it, its subject is the hearing's subject and a
         * kept selected defendant, and every linked case is kept and linked to it in the hearing.
         */
        @SuppressWarnings("PMD.ConfusingTernary") // the first failed condition names the reason
        private Optional<ContentApplication> checkApplication(final ContentApplication application,
                                                              final Set<UUID> keptCaseIds,
                                                              final Set<UUID> selectedMasterDefendantIds) {
            final ApplicationView inHearing = hearing.applications().get(application.applicationId());
            final List<UUID> linkedCaseIds = listOf(application.linkedCaseIds());
            String reason = null;
            if (inHearing == null) {
                reason = "not_in_hearing";
            } else if (application.subjectDefendantId() == null
                    || !application.subjectDefendantId().equals(inHearing.subjectMasterDefendantId())) {
                reason = "subject_not_in_hearing";
            } else if (!selectedMasterDefendantIds.contains(application.subjectDefendantId())) {
                reason = "subject_not_selected";
            } else if (!inHearing.linkedCaseIds().containsAll(linkedCaseIds)) {
                reason = "linked_case_not_in_hearing";
            } else if (!keptCaseIds.containsAll(linkedCaseIds)) {
                reason = "linked_case_not_selected";
            }

            Optional<ContentApplication> kept = Optional.empty();
            if (reason == null) {
                kept = Optional.of(new ContentApplication(application.applicationId(), application.title(),
                        application.subjectDefendantId(), application.linkedCaseIds(), application.text(),
                        keepOffences(application.offences(), inHearing.clonedOffenceIds(), Kind.CLONED_OFFENCE)));
            } else {
                removed(Kind.APPLICATION, application.applicationId(), reason);
            }
            return kept;
        }

        private List<ContentOffence> keepOffences(final List<ContentOffence> offences, final Set<UUID> inHearing,
                                                  final Kind kind) {
            final List<ContentOffence> kept = new ArrayList<>();
            for (final ContentOffence offence : listOf(offences)) {
                if (inHearing.contains(offence.offenceId())) {
                    kept.add(offence);
                } else {
                    removed(kind, offence.offenceId(), "not_in_hearing");
                }
            }
            return kept;
        }

        private void removed(final Kind kind, final UUID itemId, final String reason) {
            removals.merge(kind, 1, Integer::sum);
            meterRegistry.counter(REMOVALS_COUNTER, "kind", kind.name(), "operation", operation.name()).increment();
            log.info("Hearing check removed kind={} itemId={} reason={} hearingId={} hearingDay={} operation={}",
                    kind, itemId, reason, hearingId, hearingDay, operation);
        }
    }

    private static <T> List<T> listOf(final List<T> list) {
        return list == null ? List.of() : list;
    }
}
