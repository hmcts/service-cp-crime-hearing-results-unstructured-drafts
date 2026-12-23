package uk.gov.hmcts.cp.unstructureddrafts.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * A real Postgres for every Spring Boot test, at the version the LLD's data model was checked on.
 * {@link ServiceConnection} points the datasource at it; Flyway then runs the migrations into the
 * {@code public} schema exactly as it does in a deployed environment. Import it with
 * {@code @Import(PostgresTestConfiguration.class)}.
 */
@TestConfiguration(proxyBeanMethods = false)
public class PostgresTestConfiguration {

    /** The image the tests run against; keep in step with docker-compose.yml. */
    public static final String POSTGRES_IMAGE = "postgres:17-alpine";

    /**
     * The database and user name, as in every environment (LLD section 9).
     */
    public static final String NAME = "unstructured_drafts";

    /**
     * The test database container, started with the application context and stopped with it.
     *
     * @return the container
     */
    @Bean
    @ServiceConnection
    public PostgreSQLContainer<?> postgres() {
        return new PostgreSQLContainer<>(POSTGRES_IMAGE)
                .withDatabaseName(NAME)
                .withUsername(NAME)
                .withPassword(NAME);
    }
}
