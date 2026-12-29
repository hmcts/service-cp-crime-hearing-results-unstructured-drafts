package uk.gov.hmcts.cp.unstructureddrafts.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class AnnouncedTimesTest {

    @Test
    void parse_strictHhMm_should_answerTheTime() {
        assertThat(AnnouncedTimes.parse("10:45")).isEqualTo(LocalTime.of(10, 45));
        assertThat(AnnouncedTimes.parse("23:59")).isEqualTo(LocalTime.of(23, 59));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "25:99", "9:5", " 10:45", "10:45 ", "24:00", "10.45", "1045"})
    void parse_anythingElse_should_answerNull(final String announcedTime) {
        assertThat(AnnouncedTimes.parse(announcedTime)).isNull();
    }
}
