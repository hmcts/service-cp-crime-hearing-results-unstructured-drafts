package uk.gov.hmcts.cp.unstructureddrafts.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class ListsTest {

    @Test
    void orEmpty_absentList_should_beEmpty() {
        assertThat(Lists.<String>orEmpty(null)).isEmpty();
    }

    @Test
    void orEmpty_presentList_should_beTheSameList() {
        final List<String> list = List.of("a");

        assertThat(Lists.orEmpty(list)).isSameAs(list);
    }
}
