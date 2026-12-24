package uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto;

import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * What this service uses of a hearing, as {@code HearingDtoMapper} builds it from the
 * {@code hearing.get.hearing} answer: IDs, plus the case URNs and defendant names the load response
 * shows (design 6.3). {@link #toString()} prints IDs only (NFR-001).
 *
 * @param hearingId the hearing
 * @param magistrates whether {@code jurisdictionType} is {@code MAGISTRATES}
 * @param sittingDays the days that sit (not cancelled), as Europe/London dates, with their court
 *        centre and room
 * @param cases case ID to that case's defendants, by the case's defendant ID
 * @param applications application ID to what the hearing holds for it
 * @param caseUrns case ID to its URN (or SPI reference); a case without one is absent
 */
public record HearingSnapshot(UUID hearingId, boolean magistrates, Map<LocalDate, DayLocation> sittingDays,
                              Map<UUID, Map<UUID, DefendantView>> cases, Map<UUID, ApplicationView> applications,
                              Map<UUID, String> caseUrns) {

    @Override
    public String toString() {
        return "HearingSnapshot[hearingId=" + hearingId + ", magistrates=" + magistrates
                + ", sittingDays=" + sittingDays.keySet() + ", cases=" + cases.keySet()
                + ", applications=" + applications.keySet() + "]";
    }

    /**
     * Where a day sits: the day's own court centre and room, each falling back to the hearing's;
     * {@code null} when neither has one.
     *
     * @param courtCentreId the court centre
     * @param courtRoomId the court room
     */
    public record DayLocation(UUID courtCentreId, UUID courtRoomId) {
    }

    /**
     * A defendant on a case.
     *
     * @param masterDefendantId the person across cases
     * @param displayName "First LAST" for a person, the organisation's name, or {@code null}
     * @param offenceIds the defendant's offences on that case
     */
    public record DefendantView(UUID masterDefendantId, String displayName, Set<UUID> offenceIds) {

        @Override
        public String toString() {
            return "DefendantView[masterDefendantId=" + masterDefendantId + ", offenceIds=" + offenceIds + "]";
        }
    }

    /**
     * An application.
     *
     * @param subjectMasterDefendantId the subject's master defendant ID
     * @param linkedCaseIds the cases it is linked to
     * @param clonedOffenceIds its cloned offences
     */
    public record ApplicationView(UUID subjectMasterDefendantId, Set<UUID> linkedCaseIds,
                                  Set<UUID> clonedOffenceIds) {
    }
}
