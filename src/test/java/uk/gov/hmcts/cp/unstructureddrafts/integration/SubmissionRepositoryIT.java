package uk.gov.hmcts.cp.unstructureddrafts.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import jakarta.persistence.EntityManagerFactory;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.type.format.jackson.JacksonJsonFormatMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.cp.unstructureddrafts.domain.EmailRoute;
import uk.gov.hmcts.cp.unstructureddrafts.domain.EmailStatus;
import uk.gov.hmcts.cp.unstructureddrafts.domain.Submission;
import uk.gov.hmcts.cp.unstructureddrafts.domain.SubmissionEmail;
import uk.gov.hmcts.cp.unstructureddrafts.domain.SubmissionEmailId;
import uk.gov.hmcts.cp.unstructureddrafts.domain.SubmissionPriority;
import uk.gov.hmcts.cp.unstructureddrafts.domain.SubmissionStatus;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.ContentApplication;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.ContentCase;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.ContentDefendant;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.ContentOffence;
import uk.gov.hmcts.cp.unstructureddrafts.domain.content.SubmissionContent;
import uk.gov.hmcts.cp.unstructureddrafts.exception.DraftChangedException;
import uk.gov.hmcts.cp.unstructureddrafts.repo.SubmissionEmailRepository;
import uk.gov.hmcts.cp.unstructureddrafts.repo.SubmissionRepository;
import uk.gov.hmcts.cp.unstructureddrafts.services.DayState;
import uk.gov.hmcts.cp.unstructureddrafts.services.SubmissionQueryService;
import uk.gov.hmcts.cp.unstructureddrafts.services.SubmissionWriter;
import uk.gov.hmcts.cp.unstructureddrafts.services.SubmissionWriter.DraftOrigin;
import uk.gov.hmcts.cp.unstructureddrafts.services.SubmissionWriter.DraftValues;
import uk.gov.hmcts.cp.unstructureddrafts.support.ControllableClock;
import uk.gov.hmcts.cp.unstructureddrafts.support.PostgresTestConfiguration;
import uk.gov.hmcts.cp.unstructureddrafts.support.SubmissionRows;

/**
 * Story 2 (CRA-496), TS-201 to TS-210: the entities against {@code V1001}, the jsonb draft tree,
 * the repository queries, the read service and the writer, on a real Postgres 17. Rows are seeded
 * with SQL ({@link SubmissionRows}), never through the API. SUBMITTED rows are dormant until submit
 * ships, so they are seeded.
 */
@SpringBootTest
@Import(PostgresTestConfiguration.class)
class SubmissionRepositoryIT {

    private static final UUID HEARING = UUID.fromString("7f1c2a4e-0000-4000-8000-000000000001");
    private static final LocalDate DAY = LocalDate.parse("2026-12-01");
    private static final LocalDate OTHER_DAY = LocalDate.parse("2026-12-02");
    private static final UUID USER_A = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID USER_B = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID CENTRE = UUID.fromString("c0000000-0000-4000-8000-0000000000c1");
    private static final UUID ROOM = UUID.fromString("c0000000-0000-4000-8000-0000000000c2");
    private static final Instant SEEDED_AT = Instant.parse("2026-12-01T09:00:00Z");
    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00.123456789Z");

    private static final UUID CASE_1 = UUID.fromString("c0010000-0000-4000-8000-000000000011");
    private static final UUID CASE_2 = UUID.fromString("c0010000-0000-4000-8000-000000000012");
    private static final UUID DEFENDANT_1 = UUID.fromString("d0010000-0000-4000-8000-000000000021");
    private static final UUID DEFENDANT_2 = UUID.fromString("d0010000-0000-4000-8000-000000000022");
    private static final UUID OFFENCE_1 = UUID.fromString("0ff00000-0000-4000-8000-000000000031");
    private static final UUID OFFENCE_2 = UUID.fromString("0ff00000-0000-4000-8000-000000000032");
    private static final UUID APPLICATION_1 = UUID.fromString("a0010000-0000-4000-8000-000000000041");

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final ControllableClock CLOCK = new ControllableClock(NOW);

    @Autowired
    private SubmissionRepository submissionRepository;
    @Autowired
    private SubmissionEmailRepository submissionEmailRepository;
    @Autowired
    private SubmissionQueryService submissionQueryService;
    @Autowired
    private SubmissionWriter submissionWriter;
    @Autowired
    private EntityManagerFactory entityManagerFactory;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactionManager;
    /** Replaces the application clock, so the tests fix the time and can hold a save mid-way. */
    @TestBean(name = "clock", methodName = "controllableClock")
    private Clock applicationClock;

    private SubmissionRows rows;

    @BeforeEach
    void clearTables() {
        rows = new SubmissionRows(jdbc, transactionManager);
        rows.truncate();
        CLOCK.set(NOW);
    }

    @Test
    void context_entitiesAgainstV1001_should_start() {
        assertThat(submissionRepository).isNotNull();
        assertThat(submissionEmailRepository).isNotNull();
    }

    /**
     * Spike (design risk 2): with Jackson 2 databind on the runtime classpath (through the audit
     * filter's Swagger parser), Hibernate 7 picks its Jackson 2 mapper for {@code SqlTypes.JSON},
     * ahead of its Jackson 3 one; Spring MVC uses Jackson 3. The content records use only
     * {@code com.fasterxml.jackson.annotation}, which both read. If this fails, the mapper changed:
     * rerun the round-trip tests and decide whether to set {@code hibernate.type.json_format_mapper}.
     */
    @Test
    void spike_jsonFormatMapper_should_beHibernatesJacksonMapper() {
        assertThat(entityManagerFactory.unwrap(SessionFactoryImplementor.class).getSessionFactoryOptions()
                .getJsonFormatMapper())
                .isInstanceOf(JacksonJsonFormatMapper.class);
    }

    @Test
    void persist_content_should_roundTripExactly() {
        final SubmissionContent content = fullContent("9:5");

        final Submission saved = submissionWriter.insertDraft(HEARING, DAY, DraftOrigin.firstSave(),
                values(content, USER_A));

        final Submission loaded = submissionRepository.findById(saved.getId()).orElseThrow();
        assertThat(loaded.getContent()).isEqualTo(content);

        final JsonNode stored = JSON.readTree(rows.content(saved.getId()));
        assertThat(stored.path("schemaVersion").asInt()).isEqualTo(1);
        assertThat(stored.path("announcedTime").asString()).isEqualTo("9:5");
        assertThat(stored.path("cases").get(0).path("caseId").asString()).isEqualTo(CASE_2.toString());
        assertThat(stored.path("cases").get(1).path("caseId").asString()).isEqualTo(CASE_1.toString());
        assertThat(stored.path("cases").get(0).path("defendants").get(1).path("selected").asBoolean()).isFalse();
        assertThat(stored.path("applications").get(0).path("linkedCaseIds").get(0).asString())
                .isEqualTo(CASE_1.toString());
        assertThat(rows.content(saved.getId())).doesNotContain("caseUrn", "\"name\"", "changeType", "previousText",
                "null");
    }

    @Test
    void persist_contentWithoutAnnouncedTime_should_leaveTheKeyOut() {
        final Submission saved = submissionWriter.insertDraft(HEARING, DAY, DraftOrigin.firstSave(),
                values(fullContent(null), USER_A));

        assertThat(JSON.readTree(rows.content(saved.getId())).has("announcedTime")).isFalse();
        assertThat(submissionRepository.findById(saved.getId()).orElseThrow().getContent().announcedTime()).isNull();
    }

    @Test
    void read_unknownFieldInStoredContent_should_beIgnored() {
        final UUID id = rows.insertDraftWithContent(HEARING, DAY, "{\"schemaVersion\":1,\"futureField\":\"x\","
                + "\"cases\":[{\"caseId\":\"" + CASE_1 + "\",\"futureCaseField\":2,\"defendants\":[{\"defendantId\":\""
                + DEFENDANT_1 + "\",\"selected\":true,\"offences\":[{\"offenceId\":\"" + OFFENCE_1
                + "\",\"number\":\"1\",\"futureOffenceField\":[]}]}]}],\"applications\":[{\"applicationId\":\""
                + APPLICATION_1 + "\",\"futureApplicationField\":{}}]}");

        final SubmissionContent content = submissionRepository.findById(id).orElseThrow().getContent();

        assertThat(content.schemaVersion()).isEqualTo(1);
        assertThat(content.cases()).singleElement().satisfies(contentCase ->
                assertThat(contentCase.defendants().getFirst().offences().getFirst().offenceId()).isEqualTo(OFFENCE_1));
        assertThat(content.applications().getFirst().applicationId()).isEqualTo(APPLICATION_1);
    }

    @Test
    void writerFirstSave_newDraft_should_storeRowVersionOne() {
        final DraftValues timed = new DraftValues(fullContent("10:45"), SubmissionPriority.NON_URGENT,
                LocalTime.of(10, 45), "SYNTH_CODE", null, CENTRE, ROOM, USER_A);

        final Submission saved = submissionWriter.insertDraft(HEARING, DAY, DraftOrigin.firstSave(), timed);

        final Map<String, Object> row = rows.row(saved.getId());
        assertThat(row.get("row_version")).isEqualTo(1);
        assertThat(row.get("status")).hasToString("DRAFT");
        assertThat(row.get("submission_version")).isNull();
        assertThat(row.get("based_on_id")).isNull();
        assertThat(row.get("submission_id")).isEqualTo(saved.getSubmissionId()).isNotEqualTo(saved.getId());
        assertThat(row.get("hearing_id")).isEqualTo(HEARING);
        assertThat(row.get("announced_time")).hasToString("10:45:00");
        assertThat(row.get("updated_by")).isEqualTo(USER_A);
        assertThat(saved.getRowVersion()).isEqualTo(1);
        assertThat(submissionRepository.findById(saved.getId()).orElseThrow().isNew()).isFalse();
    }

    /**
     * The JVM may run in Europe/London (local development does), which was UTC+1 all year in 1970
     * and is UTC+1 in summer: neither the day nor the time may shift on the way to the database.
     */
    @Test
    void writerFirstSave_summerDayAndTime_should_storeThemUnshifted() {
        final LocalDate summerDay = LocalDate.parse("2026-07-01");
        final DraftValues timed = new DraftValues(fullContent("00:30"), null, LocalTime.of(0, 30), null, null,
                CENTRE, ROOM, USER_A);

        final Submission saved = submissionWriter.insertDraft(HEARING, summerDay, DraftOrigin.firstSave(), timed);

        assertThat(jdbc.queryForObject("SELECT hearing_day::text || ' ' || announced_time::text FROM submission"
                + " WHERE id = ?", String.class, saved.getId())).isEqualTo("2026-07-01 00:30:00");
        final Submission loaded = submissionRepository.findById(saved.getId()).orElseThrow();
        assertThat(loaded.getHearingDay()).isEqualTo(summerDay);
        assertThat(loaded.getAnnouncedTime()).isEqualTo(LocalTime.of(0, 30));
        assertThat(submissionRepository.findByHearingIdAndHearingDayAndStatus(HEARING, summerDay,
                SubmissionStatus.DRAFT)).isPresent();
    }

    @Test
    void writerUpdate_expectedVersion_should_bumpRowVersionAndKeepIdentity() {
        final UUID submissionId = UUID.randomUUID();
        final UUID versionId = rows.insertSubmitted(HEARING, DAY, submissionId, 1, 3, USER_B, SEEDED_AT);
        final UUID draftId = rows.insertDraft(HEARING, DAY, submissionId, versionId, 4, USER_B, SEEDED_AT);
        final Map<String, Object> before = rows.row(draftId);

        final DraftValues changes = new DraftValues(fullContent("11:15"), SubmissionPriority.URGENT,
                LocalTime.of(11, 15), "SYNTH_CODE", "SYNTH-REASON-TEXT", CENTRE, ROOM, USER_A);
        final Submission updated = submissionWriter.updateDraft(HEARING, DAY, 4, changes);

        final Map<String, Object> after = rows.row(draftId);
        assertThat(updated.getRowVersion()).isEqualTo(5);
        assertThat(after.get("row_version")).isEqualTo(5);
        for (final String identity : List.of("id", "submission_id", "hearing_id", "hearing_day", "based_on_id",
                "status", "submission_version", "submitted_at", "submitted_by")) {
            assertThat(after.get(identity)).as(identity).isEqualTo(before.get(identity));
        }
        assertThat(after.get("priority")).hasToString("URGENT");
        assertThat(after.get("announced_time")).hasToString("11:15:00");
        assertThat(after.get("reason_for_use")).isEqualTo("SYNTH_CODE");
        assertThat(after.get("reason_for_use_text")).isEqualTo("SYNTH-REASON-TEXT");
        assertThat(after.get("court_centre_id")).isEqualTo(CENTRE);
        assertThat(after.get("court_room_id")).isEqualTo(ROOM);
        assertThat(after.get("updated_by")).isEqualTo(USER_A);
        assertThat(after.get("updated_at")).isNotEqualTo(before.get("updated_at"));
        assertThat(submissionRepository.findById(draftId).orElseThrow().getContent()).isEqualTo(fullContent("11:15"));
    }

    @Test
    void writerUpdate_withSubmittedRows_should_leaveThemUnchanged() {
        final UUID submissionId = UUID.randomUUID();
        final UUID version1 = rows.insertSubmitted(HEARING, DAY, submissionId, 1, 2, USER_B, SEEDED_AT);
        final UUID version2 = rows.insertSubmitted(HEARING, DAY, submissionId, 2, 6, USER_B, SEEDED_AT);
        rows.insertDraft(HEARING, DAY, submissionId, version2, 7, USER_B, SEEDED_AT);
        final Map<String, Object> version1Before = rows.row(version1);
        final Map<String, Object> version2Before = rows.row(version2);

        submissionWriter.updateDraft(HEARING, DAY, 7, values(fullContent("12:00"), USER_A));

        assertThat(rows.row(version1)).isEqualTo(version1Before);
        assertThat(rows.row(version2)).isEqualTo(version2Before);
    }

    @Test
    void writerUpdate_staleExpectedVersion_should_throwDraftChangedAndChangeNothing() {
        final UUID draftId = rows.insertDraft(HEARING, DAY, UUID.randomUUID(), null, 4, USER_B, SEEDED_AT);
        final Map<String, Object> before = rows.row(draftId);

        assertThatThrownBy(() -> submissionWriter.updateDraft(HEARING, DAY, 3, values(fullContent(null), USER_A)))
                .isInstanceOfSatisfying(DraftChangedException.class, exception -> {
                    assertThat(exception.getUpdatedBy()).isEqualTo(USER_B);
                    assertThat(exception.getUpdatedAt()).isEqualTo(SEEDED_AT);
                });
        assertThat(rows.row(draftId)).isEqualTo(before);
    }

    @Test
    void writerUpdate_noRowForTheDay_should_throwDraftChangedWithoutSaver() {
        assertThatThrownBy(() -> submissionWriter.updateDraft(HEARING, DAY, 1, values(fullContent(null), USER_A)))
                .isInstanceOfSatisfying(DraftChangedException.class, exception -> {
                    assertThat(exception.getUpdatedBy()).isNull();
                    assertThat(exception.getUpdatedAt()).isNull();
                });
        assertThat(rows.count()).isZero();
    }

    @Test
    void writerUpdate_versionMovedOn_should_throwDraftChangedWithWinner() throws Exception {
        final UUID draftId = rows.insertDraft(HEARING, DAY, UUID.randomUUID(), null, 1, USER_B, SEEDED_AT);
        final CountDownLatch loserLoaded = new CountDownLatch(1);
        final CountDownLatch winnerCommitted = new CountDownLatch(1);
        final Instant winnerAt = Instant.parse("2026-12-01T10:05:00.654321Z");

        final CompletableFuture<Submission> loser = CompletableFuture.supplyAsync(() -> {
            CLOCK.holdNextReading(Thread.currentThread(), loserLoaded, winnerCommitted);
            return submissionWriter.updateDraft(HEARING, DAY, 1, values(fullContent("LOSER"), USER_A));
        });
        assertThat(loserLoaded.await(10, TimeUnit.SECONDS)).isTrue();
        CLOCK.set(winnerAt);
        final Submission winner = submissionWriter.updateDraft(HEARING, DAY, 1, values(fullContent("WINNER"), USER_B));
        winnerCommitted.countDown();

        assertThatThrownBy(() -> loser.get(10, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .cause()
                .isInstanceOfSatisfying(DraftChangedException.class, exception -> {
                    assertThat(exception.getUpdatedBy()).isEqualTo(USER_B);
                    assertThat(exception.getUpdatedAt()).isEqualTo(winnerAt);
                });
        assertThat(winner.getRowVersion()).isEqualTo(2);
        assertThat(rows.row(draftId).get("row_version")).isEqualTo(2);
        assertThat(submissionRepository.findById(draftId).orElseThrow().getContent().announcedTime())
                .isEqualTo("WINNER");
    }

    /**
     * The caller read an empty day; before its write, someone else saved and submitted. No DRAFT row
     * is left for the one-draft index to refuse, so only the re-check of the latest version can.
     */
    @Test
    void writerFirstSave_versionSubmittedSinceTheRead_should_throwDraftChangedAndInsertNothing() {
        rows.insertSubmitted(HEARING, DAY, UUID.randomUUID(), 1, 2, USER_B, SEEDED_AT);

        assertThatThrownBy(() -> submissionWriter.insertDraft(HEARING, DAY, DraftOrigin.firstSave(),
                values(fullContent(null), USER_A)))
                .isInstanceOfSatisfying(DraftChangedException.class,
                        exception -> assertThat(exception.getUpdatedBy()).isEqualTo(USER_B));
        assertThat(rows.count()).isOne();
    }

    /**
     * Dormant (first save after a submit): the caller read v1 as the latest; before its write,
     * someone else started a draft from v1 and submitted it as v2.
     */
    @Test
    void writerFirstSaveAfterSubmit_newerVersionSubmittedSinceTheRead_should_throwDraftChangedAndInsertNothing() {
        final UUID submissionId = UUID.randomUUID();
        final UUID version1 = rows.insertSubmitted(HEARING, DAY, submissionId, 1, 2, USER_B, SEEDED_AT);
        rows.insertSubmitted(HEARING, DAY, submissionId, 2, 4, USER_B, SEEDED_AT);

        assertThatThrownBy(() -> submissionWriter.insertDraft(HEARING, DAY,
                new DraftOrigin(submissionId, version1, 3), values(fullContent(null), USER_A)))
                .isInstanceOf(DraftChangedException.class);
        assertThat(rows.count()).isEqualTo(2);
    }

    @Test
    void writerFirstSaveAfterSubmit_basedOnTheLatestVersion_should_insertTheDraft() {
        final UUID submissionId = UUID.randomUUID();
        rows.insertSubmitted(HEARING, DAY, submissionId, 1, 2, USER_B, SEEDED_AT);
        final UUID version2 = rows.insertSubmitted(HEARING, DAY, submissionId, 2, 4, USER_B, SEEDED_AT);

        final Submission saved = submissionWriter.insertDraft(HEARING, DAY, new DraftOrigin(submissionId, version2, 5),
                values(fullContent(null), USER_A));

        assertThat(saved.getBasedOnId()).isEqualTo(version2);
        assertThat(rows.count()).isEqualTo(3);
    }

    @Test
    void writerFirstSave_draftAlreadyExists_should_throwDraftChanged() {
        rows.insertDraft(HEARING, DAY, UUID.randomUUID(), null, 1, USER_B, SEEDED_AT);

        assertThatThrownBy(() -> submissionWriter.insertDraft(HEARING, DAY, DraftOrigin.firstSave(),
                values(fullContent(null), USER_A)))
                .isInstanceOfSatisfying(DraftChangedException.class, exception -> {
                    assertThat(exception.getUpdatedBy()).isEqualTo(USER_B);
                    assertThat(exception.getUpdatedAt()).isEqualTo(SEEDED_AT);
                });
        assertThat(rows.count()).isOne();
    }

    /**
     * Dormant (first save after a submit): the existing draft shares the submission ID but sits on
     * another day, so only {@code ux_sub_one_draft_per_submission} can refuse the insert.
     */
    @Test
    void writerFirstSaveAfterSubmit_draftAlreadyExists_should_throwDraftChanged() {
        final UUID submissionId = UUID.randomUUID();
        rows.insertDraft(HEARING, OTHER_DAY, submissionId, null, 1, USER_B, SEEDED_AT);

        assertThatThrownBy(() -> submissionWriter.insertDraft(HEARING, DAY, new DraftOrigin(submissionId, null, 2),
                values(fullContent(null), USER_A)))
                .isInstanceOf(DraftChangedException.class);
        assertThat(rows.count()).isOne();
    }

    @Test
    void insert_checkViolation_should_keepRowDetailOutOfTheMessage() {
        final String resultText = "SYNTH-RESULT-TEXT-NOT-FOR-LOGS";
        final String content = "{\"schemaVersion\":1,\"cases\":[],\"applications\":[],\"text\":\"" + resultText + "\"}";

        // A DRAFT with a submission version breaks chk_sub_status_version
        final Throwable thrown = catchThrowable(() -> jdbc.update(
                "INSERT INTO submission (id, submission_id, hearing_id, hearing_day, submission_version, status,"
                        + " content, court_centre_id, court_room_id, updated_by)"
                        + " VALUES (?, ?, ?, ?, 1, 'DRAFT', ?::jsonb, ?, ?, ?)",
                UUID.randomUUID(), UUID.randomUUID(), HEARING, DAY, content, CENTRE, ROOM, USER_A));

        assertThat(thrown).isInstanceOf(DataIntegrityViolationException.class);
        final StringBuilder messages = new StringBuilder();
        for (Throwable cause = thrown; cause != null; cause = cause.getCause()) {
            messages.append(cause.getMessage()).append('\n');
        }
        assertThat(messages.toString())
                .contains("chk_sub_status_version")
                .doesNotContain("Failing row")
                .doesNotContain(resultText);
    }

    @Test
    void writer_otherConstraintViolation_should_rethrow() {
        final DraftOrigin basedOnNothing = new DraftOrigin(UUID.randomUUID(), UUID.randomUUID(), 1);

        assertThatThrownBy(() -> submissionWriter.insertDraft(HEARING, DAY, basedOnNothing,
                values(fullContent(null), USER_A)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .isNotInstanceOf(DraftChangedException.class);
        assertThat(rows.count()).isZero();
    }

    @Test
    void findDraft_onlySubmittedRow_should_findNothingAndChangeNothing() {
        final UUID versionId = rows.insertSubmitted(HEARING, DAY, UUID.randomUUID(), 1, 6, USER_B, SEEDED_AT);
        final Map<String, Object> before = rows.row(versionId);

        assertThat(submissionRepository.findByHearingIdAndHearingDayAndStatus(HEARING, DAY, SubmissionStatus.DRAFT))
                .isEmpty();
        assertThatThrownBy(() -> submissionWriter.updateDraft(HEARING, DAY, 6, values(fullContent(null), USER_A)))
                .isInstanceOfSatisfying(DraftChangedException.class,
                        exception -> assertThat(exception.getUpdatedBy()).isEqualTo(USER_B));
        assertThat(rows.row(versionId)).isEqualTo(before);
        assertThat(rows.count()).isOne();
    }

    @Test
    void queries_seededVersions_should_findLatestAndEmail() {
        final UUID submissionId = UUID.randomUUID();
        final UUID notificationId = UUID.randomUUID();
        rows.insertSubmitted(HEARING, DAY, submissionId, 1, 2, USER_B, SEEDED_AT);
        final UUID version2 = rows.insertSubmitted(HEARING, DAY, submissionId, 2, 6, USER_B, SEEDED_AT);
        rows.insertEmail(submissionId, 2, notificationId, "FAILED_TO_SEND");

        final Submission latest = submissionRepository
                .findFirstByHearingIdAndHearingDayAndStatusOrderBySubmissionVersionDesc(HEARING, DAY,
                        SubmissionStatus.SUBMITTED)
                .orElseThrow();
        assertThat(latest.getId()).isEqualTo(version2);
        assertThat(latest.getSubmissionVersion()).isEqualTo(2);
        assertThat(latest.getPriority()).isEqualTo(SubmissionPriority.URGENT);
        assertThat(latest.getAnnouncedTime()).isEqualTo(LocalTime.of(10, 45));
        assertThat(latest.getReasonForUse()).isEqualTo("SYNTH_CODE");
        assertThat(latest.getReasonForUseText()).isEqualTo("SYNTH-REASON-TEXT");
        assertThat(latest.getSubmittedAt()).isEqualTo(SEEDED_AT);
        assertThat(latest.getSubmittedBy()).isEqualTo(USER_B);
        assertThat(latest.getCourtCentreId()).isEqualTo(SubmissionRows.COURT_CENTRE);
        assertThat(latest.getCourtRoomId()).isEqualTo(SubmissionRows.COURT_ROOM);
        assertThat(submissionRepository.findSubmissionVersionById(version2)).contains(2);

        final SubmissionEmail email = submissionEmailRepository.findById(new SubmissionEmailId(submissionId, 2))
                .orElseThrow();
        assertThat(email.getId()).isEqualTo(new SubmissionEmailId(submissionId, 2));
        assertThat(email.getNotificationId()).isEqualTo(notificationId);
        assertThat(email.getEmailStatus()).isEqualTo(EmailStatus.FAILED_TO_SEND);
        assertThat(email.getEmailRoute()).isEqualTo(EmailRoute.GATEWAY);
        assertThat(email.getSentToInbox()).isEqualTo("synthetic-inbox@example.invalid");
        assertThat(email.getSentAt()).isEqualTo(Instant.parse("2026-12-01T11:00:00Z"));
        assertThat(email.getFailedAt()).isEqualTo(Instant.parse("2026-12-01T11:01:00Z"));
        assertThat(email.getErrorCode()).isEqualTo("SYNTH_ERROR");
        assertThat(email.getLateResult()).isEqualTo(EmailStatus.SENT);
        assertThat(email.getLateResultAt()).isEqualTo(Instant.parse("2026-12-01T11:02:00Z"));
    }

    @Test
    void currentState_noRows_should_beNotStartedAtVersionZero() {
        final DayState state = submissionQueryService.currentState(HEARING, DAY);

        assertThat(state.draft()).isEmpty();
        assertThat(state.latestSubmitted()).isEmpty();
        assertThat(state.latestEmail()).isEmpty();
        assertThat(state.basedOnVersion()).isNull();
        assertThat(state.status().name()).isEqualTo("NOT_STARTED");
        assertThat(state.currentVersion()).isZero();
    }

    @Test
    void currentState_draftBasedOnVersion_should_returnDraftLatestEmailAndBasedOnVersion() {
        final UUID submissionId = UUID.randomUUID();
        final UUID version1 = rows.insertSubmitted(HEARING, DAY, submissionId, 1, 2, USER_B, SEEDED_AT);
        final UUID version2 = rows.insertSubmitted(HEARING, DAY, submissionId, 2, 6, USER_B, SEEDED_AT);
        rows.insertEmail(submissionId, 2, UUID.randomUUID(), "SENT");
        final UUID draftId = rows.insertDraft(HEARING, DAY, submissionId, version1, 7, USER_A, SEEDED_AT);
        rows.insertDraft(HEARING, OTHER_DAY, UUID.randomUUID(), null, 1, USER_A, SEEDED_AT);

        final DayState state = submissionQueryService.currentState(HEARING, DAY);

        assertThat(state.draft()).hasValueSatisfying(draft -> assertThat(draft.getId()).isEqualTo(draftId));
        assertThat(state.latestSubmitted()).hasValueSatisfying(latest -> assertThat(latest.getId()).isEqualTo(version2));
        assertThat(state.latestEmail()).hasValueSatisfying(email ->
                assertThat(email.getEmailStatus()).isEqualTo(EmailStatus.SENT));
        assertThat(state.basedOnVersion()).isEqualTo(1);
        assertThat(state.status().name()).isEqualTo("DRAFT");
        assertThat(state.currentVersion()).isEqualTo(7);
    }

    @Test
    void currentState_submittedWithoutEmailRow_should_haveNoEmail() {
        rows.insertSubmitted(HEARING, DAY, UUID.randomUUID(), 1, 6, USER_B, SEEDED_AT);

        final DayState state = submissionQueryService.currentState(HEARING, DAY);

        assertThat(state.latestEmail()).isEmpty();
        assertThat(state.status().name()).isEqualTo("SUBMITTED");
        assertThat(state.currentVersion()).isEqualTo(6);
    }

    @Test
    void writerSave_clockWithNanos_should_storeMicrosecondsReturned() {
        final Instant expected = Instant.parse("2026-12-01T10:00:00.123456Z");

        final Submission saved = submissionWriter.insertDraft(HEARING, DAY, DraftOrigin.firstSave(),
                values(fullContent(null), USER_A));

        assertThat(saved.getUpdatedAt()).isEqualTo(expected);
        assertThat(submissionRepository.findById(saved.getId()).orElseThrow().getUpdatedAt()).isEqualTo(expected);
        assertThat(((Timestamp) rows.row(saved.getId()).get("updated_at")).toInstant()).isEqualTo(expected);

        CLOCK.set(Instant.parse("2026-12-01T10:30:00.999999999Z"));
        final Submission updated = submissionWriter.updateDraft(HEARING, DAY, 1, values(fullContent(null), USER_A));

        assertThat(updated.getUpdatedAt()).isEqualTo(Instant.parse("2026-12-01T10:30:00.999999Z"));
        assertThat(submissionRepository.findById(saved.getId()).orElseThrow().getUpdatedAt())
                .isEqualTo(updated.getUpdatedAt());
    }

    static Clock controllableClock() {
        return CLOCK;
    }

    private static DraftValues values(final SubmissionContent content, final UUID user) {
        return new DraftValues(content, SubmissionPriority.NON_URGENT, null, "SYNTH_CODE", null, CENTRE, ROOM, user);
    }

    /** Two cases out of ID order, an unselected defendant, an application with a cloned offence. */
    private static SubmissionContent fullContent(final String announcedTime) {
        final ContentOffence offence1 = new ContentOffence(OFFENCE_1, "1", "SYNTH-TITLE-1", "SYNTH-WORDING-1",
                "SYNTH-TEXT-1");
        final ContentOffence offence2 = new ContentOffence(OFFENCE_2, "2", "SYNTH-TITLE-2", null, "");
        final ContentCase case2 = new ContentCase(CASE_2, List.of(
                new ContentDefendant(DEFENDANT_2, true, List.of(offence2)),
                new ContentDefendant(DEFENDANT_1, false, List.of())));
        final ContentCase case1 = new ContentCase(CASE_1, List.of(
                new ContentDefendant(DEFENDANT_1, true, List.of(offence1, offence2))));
        final ContentApplication application = new ContentApplication(APPLICATION_1, "SYNTH-TITLE-A", DEFENDANT_2,
                List.of(CASE_1), "SYNTH-TEXT-A", List.of(new ContentOffence(OFFENCE_1, "1", "SYNTH-TITLE-1", null,
                        "SYNTH-TEXT-CLONED")));
        return new SubmissionContent(SubmissionContent.SCHEMA_VERSION, announcedTime, List.of(case2, case1),
                List.of(application));
    }
}
