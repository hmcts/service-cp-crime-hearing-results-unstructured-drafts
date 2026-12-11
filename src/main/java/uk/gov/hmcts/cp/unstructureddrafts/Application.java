package uk.gov.hmcts.cp.unstructureddrafts;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Spring Boot entry point for the unstructured drafts service.
 */
@SpringBootApplication
@SuppressWarnings("HideUtilityClassConstructor")
public class Application {

    /**
     * Starts the application.
     *
     * @param args startup arguments
     */
    public static void main(final String[] args) {
        SpringApplication.run(Application.class, args);
    }
}
