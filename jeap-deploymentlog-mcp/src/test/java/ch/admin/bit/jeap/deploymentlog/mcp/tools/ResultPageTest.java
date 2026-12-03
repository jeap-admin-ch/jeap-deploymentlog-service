package ch.admin.bit.jeap.deploymentlog.mcp.tools;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ResultPageTest {

    private final Source source = new Source("deploymentlog", null);

    @Test
    void nextOffset_pointsBehindThisPage_whileEntriesRemain() {
        assertThat(ResultPage.of("filters", List.of("a", "b"), 5, 1, 2, source).nextOffset()).isEqualTo(3);
    }

    @Test
    void lastPage_hasNoNextOffset() {
        assertThat(ResultPage.of("filters", List.of("d", "e"), 5, 3, 2, source).nextOffset()).isNull();
        assertThat(ResultPage.of("filters", List.of("e"), 5, 4, 2, source).nextOffset()).isNull();
    }

    @Test
    void emptyPage_hasNoNextOffset_evenIfTotalSaysOtherwise() {
        assertThat(ResultPage.of("filters", List.of(), 5, 2, 2, source).nextOffset()).isNull();
    }
}
