package uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto;

import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * What this service uses of a hearing, as {@code HearingDtoMapper} builds it from the
 * {@code hearing.get.hearing} answer. IDs only: no names, URNs or wording.
 *
 * @param hearingId the hearing
 * @param magistrates whether {@code jurisdictionType} is {@code MAGISTRATES}
 * @param sittingDays the days that sit (not cancelled), as Europe/London dates, with their court
 *        centre and room
 * @param cases case ID to that case's defendants, by the case's defendant ID
 * @param applications application ID to what the hearing holds for it
 */
public record HearingSnapshot(UUID hearingId, boolean magistrates, Map<LocalDate, DayLocation> sittingDays,
                              Map<UUID, Map<UUID, DefendantView>> cases, Map<UUID, ApplicationView> applications) {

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
     * @param offenceIds the defendant's offences on that case
     */
    public record DefendantView(UUID masterDefendantId, Set<UUID> offenceIds) {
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
