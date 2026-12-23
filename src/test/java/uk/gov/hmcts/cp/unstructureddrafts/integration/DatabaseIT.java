package uk.gov.hmcts.cp.unstructureddrafts.integration;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.annotation.Resource;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import uk.gov.hmcts.cp.unstructureddrafts.support.PostgresTestConfiguration;

/**
 * The service starts against Postgres 17, Flyway applies the migrations to the {@code public}
 * schema, and the tables match the LLD data model (section 2).
 */
@SpringBootTest
@Import(PostgresTestConfiguration.class)
class DatabaseIT {

    private static final String SCHEMA = "public";

    private static final String COLUMNS_SQL = "SELECT column_name FROM information_schema.columns"
            + " WHERE table_schema = 'public' AND table_name = ? ORDER BY ordinal_position";

    @Resource
    private JdbcClient jdbcClient;

    @Test
    void the_database_should_be_postgres_17() {
        final String version = jdbcClient.sql("SHOW server_version").query(String.class).single();

        assertThat(version).startsWith("17.");
    }

    @Test
    void flyway_should_create_the_service_schema() {
        final Long schemas = jdbcClient.sql("SELECT count(*) FROM information_schema.schemata WHERE schema_name = ?")
                .param(SCHEMA).query(Long.class).single();

        assertThat(schemas).isEqualTo(1L);
    }

    @Test
    void flyway_should_record_the_migrations_in_the_service_schema() {
        final List<String> applied = jdbcClient
                .sql("SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank")
                .query(String.class).list();

        assertThat(applied).containsExactly("1001");
    }

    @Test
    void connections_should_work_in_the_service_schema() {
        final String schema = jdbcClient.sql("SELECT current_schema()").query(String.class).single();

        assertThat(schema).isEqualTo(SCHEMA);
    }

    @Test
    void submission_should_have_the_lld_columns() {
        final List<String> columns = jdbcClient.sql(COLUMNS_SQL).param("submission").query(String.class).list();

        assertThat(columns).containsExactly("id", "submission_id", "hearing_id", "hearing_day",
                "submission_version", "status", "based_on_id", "row_version", "priority", "announced_time",
                "reason_for_use", "reason_for_use_text", "content", "court_centre_id", "court_room_id",
                "updated_at", "updated_by", "submitted_at", "submitted_by");
    }

    @Test
    void submission_email_should_have_the_lld_columns() {
        final List<String> columns = jdbcClient.sql(COLUMNS_SQL).param("submission_email").query(String.class).list();

        assertThat(columns).containsExactly("submission_id", "submission_version", "notification_id",
                "email_status", "email_route", "sent_to_inbox", "sent_at", "failed_at", "error_code",
                "late_result", "late_result_at");
    }

    @Test
    void submission_should_have_only_the_lld_indexes() {
        final List<String> indexes = jdbcClient
                .sql("SELECT indexname FROM pg_indexes WHERE schemaname = 'public' AND tablename = ? ORDER BY indexname")
                .param("submission").query(String.class).list();

        assertThat(indexes).containsExactly("pk_submission", "uq_sub_hearing_day_version",
                "uq_sub_submission_id_version", "ux_sub_one_draft_per_hearing_day");
    }
}
