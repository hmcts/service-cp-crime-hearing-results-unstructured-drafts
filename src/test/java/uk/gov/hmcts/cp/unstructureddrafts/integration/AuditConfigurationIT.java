package uk.gov.hmcts.cp.unstructureddrafts.integration;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.annotation.Resource;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import uk.gov.hmcts.cp.filter.audit.AuditFilter;
import uk.gov.hmcts.cp.unstructureddrafts.support.PostgresTestConfiguration;

/**
 * The HMCTS audit filter is wired from configuration: off by default, and registered when an
 * environment sets {@code audit.http.enabled}. When enabled it reads path parameter names from the
 * API contract's OpenAPI document ({@code openapi/openapi-spec.yml} in the contract artefact), and the
 * application fails to start if that document is missing, so the enabled case also proves the
 * contract is on the classpath. The broker connection is only opened when the first audit message is
 * sent, so no broker is needed to prove the wiring.
 */
class AuditConfigurationIT {

    @Nested
    @SpringBootTest
    @Import(PostgresTestConfiguration.class)
    class WhenDisabled {

        @Resource
        private ApplicationContext context;

        @Test
        void the_audit_filter_should_not_be_registered_by_default() {
            assertThat(context.getBeanNamesForType(AuditFilter.class)).isEmpty();
        }
    }

    @Nested
    @SpringBootTest(properties = {"audit.http.enabled=true", "cp.audit.hosts=localhost", "cp.audit.port=61616"})
    @Import(PostgresTestConfiguration.class)
    class WhenEnabled {

        @Resource
        private ApplicationContext context;

        @Test
        void the_audit_filter_should_be_registered_when_enabled() {
            assertThat(context.getBeanNamesForType(AuditFilter.class)).hasSize(1);
        }
    }
}
