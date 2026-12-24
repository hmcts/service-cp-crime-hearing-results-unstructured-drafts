package uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.mapper;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingResponse.CourtApplication;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingResponse.CourtApplicationCase;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingResponse.CourtCentre;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingResponse.CourtOrderOffence;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingResponse.Defendant;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingResponse.Hearing;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingResponse.HearingDay;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingResponse.Offence;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingResponse.ProsecutionCase;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingSnapshot;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingSnapshot.ApplicationView;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingSnapshot.DayLocation;
import uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto.HearingSnapshot.DefendantView;

/**
 * Turns the {@code hearing.get.hearing} answer into a {@link HearingSnapshot} (design 6.3). A
 * missing list reads as empty; entries without an ID are skipped.
 */
@Component
@SuppressWarnings("PMD.AvoidInstantiatingObjectsInLoops") // one view per hearing entry is the point
public class HearingDtoMapper {

    /** Sitting days are London dates: a sitting at 00:30 BST is 23:30 UTC the day before. */
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Europe/London");

    private static final String MAGISTRATES = "MAGISTRATES";

    /**
     * Builds the snapshot.
     *
     * @param hearing the hearing, with an ID
     * @return the snapshot
     */
    public HearingSnapshot toSnapshot(final Hearing hearing) {
        return new HearingSnapshot(
                hearing.id(),
                MAGISTRATES.equals(hearing.jurisdictionType()),
                sittingDays(hearing),
                cases(hearing.prosecutionCases()),
                applications(hearing.courtApplications()));
    }

    private Map<LocalDate, DayLocation> sittingDays(final Hearing hearing) {
        final CourtCentre centre = hearing.courtCentre();
        final UUID centreId = centre == null ? null : centre.id();
        final UUID roomId = centre == null ? null : centre.roomId();
        final Map<LocalDate, DayLocation> days = new LinkedHashMap<>();
        for (final HearingDay day : listOf(hearing.hearingDays())) {
            if (day.sittingDay() != null && !Boolean.TRUE.equals(day.isCancelled())) {
                days.putIfAbsent(day.sittingDay().atZone(BUSINESS_ZONE).toLocalDate(), new DayLocation(
                        day.courtCentreId() == null ? centreId : day.courtCentreId(),
                        day.courtRoomId() == null ? roomId : day.courtRoomId()));
            }
        }
        return days;
    }

    private Map<UUID, Map<UUID, DefendantView>> cases(final List<ProsecutionCase> prosecutionCases) {
        final Map<UUID, Map<UUID, DefendantView>> cases = new LinkedHashMap<>();
        for (final ProsecutionCase prosecutionCase : listOf(prosecutionCases)) {
            if (prosecutionCase.id() != null) {
                final Map<UUID, DefendantView> defendants = new LinkedHashMap<>();
                for (final Defendant defendant : listOf(prosecutionCase.defendants())) {
                    if (defendant.id() != null) {
                        defendants.put(defendant.id(),
                                new DefendantView(defendant.masterDefendantId(), offenceIds(defendant.offences())));
                    }
                }
                cases.put(prosecutionCase.id(), defendants);
            }
        }
        return cases;
    }

    /**
     * An application's linked cases and cloned offences come from {@code courtApplicationCases} and,
     * for a breach, from {@code courtOrder.courtOrderOffences} (ADR-006).
     */
    private Map<UUID, ApplicationView> applications(final List<CourtApplication> courtApplications) {
        final Map<UUID, ApplicationView> applications = new LinkedHashMap<>();
        for (final CourtApplication application : listOf(courtApplications)) {
            if (application.id() != null) {
                final Set<UUID> linkedCaseIds = new LinkedHashSet<>();
                final Set<UUID> clonedOffenceIds = new LinkedHashSet<>();
                for (final CourtApplicationCase linked : listOf(application.courtApplicationCases())) {
                    addIfPresent(linkedCaseIds, linked.prosecutionCaseId());
                    clonedOffenceIds.addAll(offenceIds(linked.offences()));
                }
                if (application.courtOrder() != null) {
                    for (final CourtOrderOffence orderOffence : listOf(application.courtOrder().courtOrderOffences())) {
                        addIfPresent(linkedCaseIds, orderOffence.prosecutionCaseId());
                        if (orderOffence.offence() != null) {
                            addIfPresent(clonedOffenceIds, orderOffence.offence().id());
                        }
                    }
                }
                applications.put(application.id(),
                        new ApplicationView(subjectMasterDefendantId(application), linkedCaseIds, clonedOffenceIds));
            }
        }
        return applications;
    }

    private static UUID subjectMasterDefendantId(final CourtApplication application) {
        final UUID id;
        if (application.subject() == null || application.subject().masterDefendant() == null) {
            id = null;
        } else {
            id = application.subject().masterDefendant().masterDefendantId();
        }
        return id;
    }

    private static Set<UUID> offenceIds(final List<Offence> offences) {
        final Set<UUID> ids = new LinkedHashSet<>();
        for (final Offence offence : listOf(offences)) {
            addIfPresent(ids, offence.id());
        }
        return ids;
    }

    private static void addIfPresent(final Set<UUID> ids, final UUID id) {
        if (id != null) {
            ids.add(id);
        }
    }

    private static <T> List<T> listOf(final List<T> list) {
        return list == null ? List.of() : list;
    }
}
