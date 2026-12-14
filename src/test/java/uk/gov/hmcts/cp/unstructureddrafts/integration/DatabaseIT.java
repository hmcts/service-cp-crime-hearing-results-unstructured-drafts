package uk.gov.hmcts.cp.unstructureddrafts.integration;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.annotation.Resource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import uk.gov.hmcts.cp.unstructureddrafts.support.PostgresTestConfiguration;

/**
 * The service starts against Postgres 17, Flyway creates the service's own schema and applies the
 * migrations there, and every connection works in that schema.
 */
@SpringBootTest
@Import(PostgresTestConfiguration.class)
class DatabaseIT {

    private static final String SCHEMA = "unstructured_drafts";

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
        final Boolean firstMigrationApplied = jdbcClient
                .sql("SELECT success FROM unstructured_drafts.flyway_schema_history WHERE version = '1000'")
                .query(Boolean.class).single();

        assertThat(firstMigrationApplied).isTrue();
    }

    @Test
    void connections_should_work_in_the_service_schema() {
        final String schema = jdbcClient.sql("SELECT current_schema()").query(String.class).single();

        assertThat(schema).isEqualTo(SCHEMA);
    }
}
