package ch.admin.bit.jeap.deploymentlog.docgen.view;

import ch.admin.bit.jeap.deploymentlog.docgen.view.DriftCalculator.Stage;
import ch.admin.bit.jeap.deploymentlog.domain.VersionNumber;
import org.junit.jupiter.api.Test;

import java.util.List;

import static ch.admin.bit.jeap.deploymentlog.docgen.view.DriftMarking.CONSISTENT;
import static ch.admin.bit.jeap.deploymentlog.docgen.view.DriftMarking.LOWER_NEXT_STAGE;
import static ch.admin.bit.jeap.deploymentlog.docgen.view.DriftMarking.MISSING_NEXT_STAGE;
import static ch.admin.bit.jeap.deploymentlog.docgen.view.DriftMarking.NONE;
import static org.assertj.core.api.Assertions.assertThat;

class DriftCalculatorTest {

    @Test
    void sameVersionOnEveryNonDevelopmentStage_isConsistent_developmentIsNotCompared() {
        assertThat(DriftCalculator.markings(List.of(dev("2.0.0"), stage("1.0.0"), stage("1.0.0"))))
                .containsExactly(NONE, CONSISTENT, CONSISTENT);
    }

    @Test
    void lowerVersionOnTheNextStage() {
        assertThat(DriftCalculator.markings(List.of(dev("1.0.0"), stage("1.1.0"), stage("1.0.0"))))
                .containsExactly(NONE, LOWER_NEXT_STAGE, NONE);
    }

    @Test
    void higherVersionOnTheNextStage_isNoDrift() {
        assertThat(DriftCalculator.markings(List.of(stage("1.0.0"), stage("1.1.0"))))
                .containsExactly(NONE, NONE);
    }

    @Test
    void missingNextStage() {
        assertThat(DriftCalculator.markings(List.of(dev("1.0.0"), stage("1.0.0"), absent())))
                .containsExactly(NONE, MISSING_NEXT_STAGE, NONE);
    }

    @Test
    void noVersionAnywhere_isNoDrift() {
        assertThat(DriftCalculator.markings(List.of(absent(), absent())))
                .containsExactly(NONE, NONE);
    }

    @Test
    void absentStageBeforeAPresentOne_isNoDrift() {
        assertThat(DriftCalculator.markings(List.of(absent(), stage("1.0.0"), stage("1.0.0"))))
                .containsExactly(NONE, NONE, NONE);
    }

    private static Stage stage(String version) {
        return new Stage(VersionNumber.of(version), false);
    }

    private static Stage dev(String version) {
        return new Stage(VersionNumber.of(version), true);
    }

    private static Stage absent() {
        return new Stage(null, false);
    }
}
