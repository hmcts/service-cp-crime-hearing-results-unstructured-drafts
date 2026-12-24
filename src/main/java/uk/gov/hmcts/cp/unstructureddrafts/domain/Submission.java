package uk.gov.hmcts.cp.unstructureddrafts.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import lombok.ToString;
import org.hibernate.annotations.JdbcType;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.hibernate.type.descriptor.jdbc.LocalTimeJdbcType;
import org.springframework.data.domain.Persistable;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.SubmissionContent;

/**
 * One row of {@code submission} ({@code V1001}, LLD section 2): the working draft of a hearing
 * sitting day, or one of its submitted versions.
 *
 * <p><b>{@code content} holds what the user entered; the typed columns are copies</b> (ADR-001).
 * In particular {@code content.announcedTime} keeps the time exactly as entered, and
 * {@link #announcedTime} holds it only when it is a valid {@code HH:mm}; submit validates it later,
 * and from then on the version's column is authoritative.</p>
 *
 * <p>{@link #rowVersion} is the JPA version (ADR-010): every update is
 * {@code ... WHERE id = ? AND row_version = ?}, so a competing save fails the check. A new row is
 * persisted with the row version the service chose (1 for a first save), never merged:
 * {@link #isNew()} is true until the row is persisted or loaded, so Spring Data calls
 * {@code persist}. The identity columns are never updated. A SUBMITTED row is never changed by a
 * save: the writer only loads the day's DRAFT row.</p>
 *
 * <p>The two tables are linked by plain columns, not a JPA relationship. Users are stored by ID only.
 * {@code toString()} prints only the fields marked {@code @ToString.Include} (IDs, status and
 * versions), never content or reason wording (NFR-001): a new field stays out until it is marked.</p>
 */
@Getter
@Setter
@ToString(onlyExplicitlyIncluded = true)
@Entity
@Table(name = "submission")
public class Submission implements Persistable<UUID> {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    @ToString.Include
    private UUID id;

    @Column(name = "submission_id", nullable = false, updatable = false)
    @ToString.Include
    private UUID submissionId;

    @Column(name = "hearing_id", nullable = false, updatable = false)
    @ToString.Include
    private UUID hearingId;

    @Column(name = "hearing_day", nullable = false, updatable = false)
    @ToString.Include
    private LocalDate hearingDay;

    /** Null while DRAFT, set once SUBMITTED ({@code chk_sub_status_version}). */
    @Column(name = "submission_version")
    @ToString.Include
    private Integer submissionVersion;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Column(name = "status", nullable = false, columnDefinition = "submission_status_enum")
    @ToString.Include
    private SubmissionStatus status;

    @Column(name = "based_on_id", updatable = false)
    private UUID basedOnId;

    /**
     * Starts at 0, Hibernate's seed for an integer version, in a new instance. Hibernate reads the
     * version of a new instance to decide what "unsaved" means: left null, any non-null version
     * marks an instance as detached, and {@code persist} of a new row with version 1 fails ("Detached
     * entity passed to persist", Hibernate 7). Equal to the seed, the version decides nothing, so
     * {@code persist} treats the instance as new and stores the version the writer set (ADR-010).
     */
    @Version
    @Column(name = "row_version", nullable = false)
    @ToString.Include
    private Integer rowVersion = 0;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Column(name = "priority", columnDefinition = "submission_priority_enum")
    private SubmissionPriority priority;

    /**
     * Typed copy of {@code content.announcedTime}: null unless that is a valid {@code HH:mm}. Bound
     * as a {@code LocalTime} directly: through {@code java.sql.Time} with
     * {@code hibernate.jdbc.time_zone} UTC it would be shifted by the JVM zone's 1970 offset (an hour
     * for Europe/London).
     */
    @JdbcType(LocalTimeJdbcType.class)
    @Column(name = "announced_time")
    private LocalTime announcedTime;

    @Column(name = "reason_for_use", length = 50)
    private String reasonForUse;

    @Column(name = "reason_for_use_text", length = 200)
    private String reasonForUseText;

    /** What the user entered: the draft tree and the announced time as typed. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "content", nullable = false, columnDefinition = "jsonb")
    private SubmissionContent content;

    @Column(name = "court_centre_id", nullable = false)
    private UUID courtCentreId;

    @Column(name = "court_room_id", nullable = false)
    private UUID courtRoomId;

    /** Truncated to microseconds by the writer, so what a save returns equals what a load reads. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "updated_by", nullable = false)
    private UUID updatedBy;

    @Column(name = "submitted_at")
    private Instant submittedAt;

    @Column(name = "submitted_by")
    private UUID submittedBy;

    @Transient
    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private boolean newRow = true;

    /**
     * Whether the row is yet to be persisted, so Spring Data persists rather than merges it.
     *
     * @return true until the row is persisted or loaded
     */
    @Override
    public boolean isNew() {
        return newRow;
    }

    /**
     * Records that the row exists in the database (after persist or load).
     */
    @PostLoad
    @PostPersist
    protected void markPersisted() {
        newRow = false;
    }
}
