package uk.gov.hmcts.cp.unstructureddrafts.clients.hearing.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The part of the {@code hearing.get.hearing} answer this service reads: IDs and the few fields the
 * hearing check and the save need, nothing else. Every other field of the answer (names,
 * addresses, wording, notes, ...) is ignored when it is read and never held (NFR-001).
 *
 * @param hearing the hearing, absent when hearing does not know it
 */
public record HearingResponse(Hearing hearing) {

    /**
     * The hearing.
     *
     * @param id the hearing ID
     * @param jurisdictionType {@code MAGISTRATES} or {@code CROWN}
     * @param courtCentre the hearing's court centre and room
     * @param hearingDays the sitting days
     * @param prosecutionCases the cases
     * @param courtApplications the applications
     */
    public record Hearing(UUID id, String jurisdictionType, CourtCentre courtCentre, List<HearingDay> hearingDays,
                          List<ProsecutionCase> prosecutionCases, List<CourtApplication> courtApplications) {
    }

    /**
     * A court centre and room.
     *
     * @param id the court centre
     * @param roomId the court room
     */
    public record CourtCentre(UUID id, UUID roomId) {
    }

    /**
     * One sitting day.
     *
     * @param sittingDay the start, as an instant
     * @param isCancelled whether the day is cancelled
     * @param courtCentreId the day's court centre
     * @param courtRoomId the day's court room
     */
    public record HearingDay(Instant sittingDay, Boolean isCancelled, UUID courtCentreId, UUID courtRoomId) {
    }

    /**
     * A case.
     *
     * @param id the case
     * @param prosecutionCaseIdentifier its URN or SPI reference
     * @param defendants its defendants
     */
    public record ProsecutionCase(UUID id, ProsecutionCaseIdentifier prosecutionCaseIdentifier,
                                  List<Defendant> defendants) {
    }

    /**
     * A case's reference: the URN, or for SPI cases the prosecution authority reference.
     *
     * @param caseURN the URN
     * @param prosecutionAuthorityReference the SPI reference
     */
    public record ProsecutionCaseIdentifier(String caseURN, String prosecutionAuthorityReference) {

        @Override
        public String toString() {
            return "ProsecutionCaseIdentifier[redacted]";
        }
    }

    /**
     * A defendant on a case.
     *
     * @param id the case's defendant ID
     * @param masterDefendantId the person across cases
     * @param personDefendant the person's details, for a person
     * @param legalEntityDefendant the organisation, for an organisation
     * @param offences the defendant's offences
     */
    public record Defendant(UUID id, UUID masterDefendantId, PersonDefendant personDefendant,
                            LegalEntityDefendant legalEntityDefendant, List<Offence> offences) {
    }

    /**
     * A defendant who is a person.
     *
     * @param personDetails the name
     */
    public record PersonDefendant(PersonDetails personDetails) {
    }

    /**
     * A person's name.
     *
     * @param firstName the first name
     * @param lastName the last name
     */
    public record PersonDetails(String firstName, String lastName) {

        @Override
        public String toString() {
            return "PersonDetails[redacted]";
        }
    }

    /**
     * A defendant that is an organisation.
     *
     * @param organisation the organisation
     */
    public record LegalEntityDefendant(Organisation organisation) {
    }

    /**
     * An organisation's name.
     *
     * @param name the name
     */
    public record Organisation(String name) {

        @Override
        public String toString() {
            return "Organisation[redacted]";
        }
    }

    /**
     * An offence, by ID only.
     *
     * @param id the offence
     */
    public record Offence(UUID id) {
    }

    /**
     * An application.
     *
     * @param id the application
     * @param subject who the application is about
     * @param courtApplicationCases the linked cases, with cloned offences
     * @param courtOrder the order a breach is about, with its offences
     */
    public record CourtApplication(UUID id, Subject subject, List<CourtApplicationCase> courtApplicationCases,
                                   CourtOrder courtOrder) {
    }

    /**
     * The subject of an application.
     *
     * @param masterDefendant the subject as a master defendant
     */
    public record Subject(MasterDefendant masterDefendant) {
    }

    /**
     * A master defendant.
     *
     * @param masterDefendantId the person across cases
     */
    public record MasterDefendant(UUID masterDefendantId) {
    }

    /**
     * A case linked to an application.
     *
     * @param prosecutionCaseId the case
     * @param offences the cloned offences
     */
    public record CourtApplicationCase(UUID prosecutionCaseId, List<Offence> offences) {
    }

    /**
     * The order a breach application is about.
     *
     * @param courtOrderOffences the order's offences
     */
    public record CourtOrder(List<CourtOrderOffence> courtOrderOffences) {
    }

    /**
     * An offence of an order.
     *
     * @param prosecutionCaseId the case
     * @param offence the cloned offence
     */
    public record CourtOrderOffence(UUID prosecutionCaseId, Offence offence) {
    }
}
