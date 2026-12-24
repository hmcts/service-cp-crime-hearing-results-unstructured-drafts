package uk.gov.hmcts.cp.unstructureddrafts.domain;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * One row of {@code submission_email} ({@code V1001}): the email of one submitted version and its
 * outcome. Read only here: submit writes it, in a later ticket. Linked to {@code submission} by
 * plain columns, not a JPA relationship. {@code sent_to_inbox} is the courthouse admin inbox, not a
 * person's address; no {@code toString()} prints it.
 */
@Getter
@Entity
@Immutable
@Table(name = "submission_email")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SubmissionEmail {

    @EmbeddedId
    private SubmissionEmailId id;

    @Column(name = "notification_id")
    private UUID notificationId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Column(name = "email_status", nullable = false, columnDefinition = "submission_email_status_enum")
    private EmailStatus emailStatus;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Column(name = "email_route", columnDefinition = "submission_email_route_enum")
    private EmailRoute emailRoute;

    @Column(name = "sent_to_inbox", length = 320)
    private String sentToInbox;

    @Column(name = "sent_at")
    private Instant sentAt;

    @Column(name = "failed_at")
    private Instant failedAt;

    @Column(name = "error_code", length = 64)
    private String errorCode;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Column(name = "late_result", columnDefinition = "submission_email_status_enum")
    private EmailStatus lateResult;

    @Column(name = "late_result_at")
    private Instant lateResultAt;
}
