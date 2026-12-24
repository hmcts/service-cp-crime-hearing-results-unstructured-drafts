package uk.gov.hmcts.cp.unstructureddrafts.support;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Seeds {@code submission} and {@code submission_email} rows directly with SQL, never through the
 * service, so tests can set up states the API cannot reach yet (SUBMITTED versions are dormant until
 * submit ships), and reads rows back as column maps for before and after comparisons. Every row
 * satisfies the {@code V1001} checks. Synthetic data only. The pool runs with auto-commit off, so
 * every write is committed in its own transaction.
 */
public class SubmissionRows {

    /** The smallest valid content: schema version 1, an empty tree. */
    public static final String EMPTY_CONTENT = "{\"schemaVersion\":1,\"cases\":[],\"applications\":[]}";

    /** A synthetic court centre. */
    public static final UUID COURT_CENTRE = UUID.fromString("c0000000-0000-4000-8000-000000000001");
    /** A synthetic court room. */
    public static final UUID COURT_ROOM = UUID.fromString("c0000000-0000-4000-8000-000000000002");

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;

    /**
     * Creates the helper.
     *
     * @param jdbc the test database
     * @param transactionManager commits each write
     */
    public SubmissionRows(final JdbcTemplate jdbc, final PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    /**
     * Removes every row from both tables.
     */
    public void truncate() {
        transaction.executeWithoutResult(status -> jdbc.execute("TRUNCATE submission_email, submission CASCADE"));
    }

    /**
     * Seeds a DRAFT row with empty content.
     *
     * @param hearingId the hearing
     * @param hearingDay the day
     * @param submissionId the submission ID
     * @param basedOnId the version it is based on, or {@code null}
     * @param rowVersion the row version
     * @param updatedBy the saver
     * @param updatedAt when it was saved
     * @return the row ID
     */
    public UUID insertDraft(final UUID hearingId, final LocalDate hearingDay, final UUID submissionId,
                            final UUID basedOnId, final int rowVersion, final UUID updatedBy, final Instant updatedAt) {
        return insert(hearingId, hearingDay, submissionId, null, "DRAFT", basedOnId, rowVersion, updatedBy,
                updatedAt, EMPTY_CONTENT);
    }

    /**
     * Seeds a DRAFT row with the given content JSON.
     *
     * @param hearingId the hearing
     * @param hearingDay the day
     * @param contentJson the content, as JSON
     * @return the row ID
     */
    public UUID insertDraftWithContent(final UUID hearingId, final LocalDate hearingDay, final String contentJson) {
        return insert(hearingId, hearingDay, UUID.randomUUID(), null, "DRAFT", null, 1, UUID.randomUUID(),
                Instant.parse("2026-12-01T09:00:00Z"), contentJson);
    }

    /**
     * Seeds a SUBMITTED row (a version) with empty content.
     *
     * @param hearingId the hearing
     * @param hearingDay the day
     * @param submissionId the submission ID
     * @param version the submission version
     * @param rowVersion the row version
     * @param updatedBy the saver
     * @param updatedAt when it was saved
     * @return the row ID
     */
    public UUID insertSubmitted(final UUID hearingId, final LocalDate hearingDay, final UUID submissionId,
                                final int version, final int rowVersion, final UUID updatedBy,
                                final Instant updatedAt) {
        final UUID id = insert(hearingId, hearingDay, submissionId, version, "SUBMITTED", null, rowVersion,
                updatedBy, updatedAt, EMPTY_CONTENT);
        write("UPDATE submission SET priority = 'URGENT'::submission_priority_enum, announced_time = '10:45',"
                        + " reason_for_use = 'SYNTH_CODE', reason_for_use_text = 'SYNTH-REASON-TEXT',"
                        + " submitted_at = ?, submitted_by = ? WHERE id = ?",
                Timestamp.from(updatedAt), updatedBy, id);
        return id;
    }

    /**
     * Seeds the email row of a version, with every column set.
     *
     * @param submissionId the submission ID
     * @param version the submission version
     * @param notificationId the gateway notification ID
     * @param status the email status
     */
    public void insertEmail(final UUID submissionId, final int version, final UUID notificationId,
                            final String status) {
        write("INSERT INTO submission_email (submission_id, submission_version, notification_id, email_status,"
                        + " email_route, sent_to_inbox, sent_at, failed_at, error_code, late_result, late_result_at)"
                        + " VALUES (?, ?, ?, ?::submission_email_status_enum, 'GATEWAY'::submission_email_route_enum,"
                        + " 'synthetic-inbox@example.invalid', ?, ?, 'SYNTH_ERROR', 'SENT'::submission_email_status_enum, ?)",
                submissionId, version, notificationId, status,
                Timestamp.from(Instant.parse("2026-12-01T11:00:00Z")),
                Timestamp.from(Instant.parse("2026-12-01T11:01:00Z")),
                Timestamp.from(Instant.parse("2026-12-01T11:02:00Z")));
    }

    /**
     * Reads a row as a map of column to value.
     *
     * @param id the row ID
     * @return the row
     */
    public Map<String, Object> row(final UUID id) {
        return jdbc.queryForMap("SELECT * FROM submission WHERE id = ?", id);
    }

    /**
     * Reads a row's content as stored, as JSON text.
     *
     * @param id the row ID
     * @return the jsonb value as text
     */
    public String content(final UUID id) {
        return jdbc.queryForObject("SELECT content::text FROM submission WHERE id = ?", String.class, id);
    }

    /**
     * Counts the rows of {@code submission}.
     *
     * @return the row count
     */
    public int count() {
        final Integer count = jdbc.queryForObject("SELECT count(*) FROM submission", Integer.class);
        return count == null ? 0 : count;
    }

    private UUID insert(final UUID hearingId, final LocalDate hearingDay, final UUID submissionId,
                        final Integer version, final String status, final UUID basedOnId, final int rowVersion,
                        final UUID updatedBy, final Instant updatedAt, final String contentJson) {
        final UUID id = UUID.randomUUID();
        write("INSERT INTO submission (id, submission_id, hearing_id, hearing_day, submission_version, status,"
                        + " based_on_id, row_version, content, court_centre_id, court_room_id, updated_at, updated_by)"
                        + " VALUES (?, ?, ?, ?, ?, ?::submission_status_enum, ?, ?, ?::jsonb, ?, ?, ?, ?)",
                id, submissionId, hearingId, hearingDay, version, status, basedOnId, rowVersion, contentJson,
                COURT_CENTRE, COURT_ROOM, Timestamp.from(updatedAt), updatedBy);
        return id;
    }

    private void write(final String sql, final Object... arguments) {
        transaction.executeWithoutResult(status -> jdbc.update(sql, arguments));
    }
}
