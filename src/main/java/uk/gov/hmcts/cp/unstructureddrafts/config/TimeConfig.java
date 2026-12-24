package uk.gov.hmcts.cp.unstructureddrafts.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The clock the service reads the time from, in UTC, so tests can fix it.
 */
@Configuration(proxyBeanMethods = false)
public class TimeConfig {

    /**
     * The system clock in UTC.
     *
     * @return the clock
     */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
