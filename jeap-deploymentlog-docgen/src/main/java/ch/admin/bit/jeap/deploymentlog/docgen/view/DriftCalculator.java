package ch.admin.bit.jeap.deploymentlog.docgen.view;

import ch.admin.bit.jeap.deploymentlog.domain.VersionNumber;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * The drift markings of one component across the stages of its system, shared by the system page and the docs API.
 */
public final class DriftCalculator {

    private DriftCalculator() {
    }

    /**
     * @param stages the stages of the system in staging order, each with the version the component runs there
     * @return the marking per stage, in the order of {@code stages}
     */
    public static List<DriftMarking> markings(List<Stage> stages) {
        List<DriftMarking> markings = new ArrayList<>(Collections.nCopies(stages.size(), DriftMarking.NONE));
        List<Integer> compared = new ArrayList<>();
        for (int index = 0; index < stages.size(); index++) {
            if (!stages.get(index).development()) {
                compared.add(index);
            }
        }
        List<VersionNumber> versions = compared.stream().map(index -> stages.get(index).version()).toList();

        if (allIdentical(versions)) {
            compared.forEach(index -> markings.set(index, DriftMarking.CONSISTENT));
            return markings;
        }
        for (int position = 0; position + 1 < compared.size(); position++) {
            markings.set(compared.get(position), nextStageMarking(versions.get(position), versions.get(position + 1)));
        }
        return markings;
    }

    private static boolean allIdentical(List<VersionNumber> versions) {
        if (versions.stream().allMatch(Objects::isNull)) {
            return false;
        }
        // A stage without a version counts as a version of its own
        return versions.stream().distinct().count() <= 1;
    }

    private static DriftMarking nextStageMarking(VersionNumber actual, VersionNumber next) {
        if (actual == null && next == null) {
            return DriftMarking.NONE;
        }
        if (next == null) {
            return DriftMarking.MISSING_NEXT_STAGE;
        }
        if (actual == null) {
            return DriftMarking.NONE;
        }
        return next.compareTo(actual) < 0 ? DriftMarking.LOWER_NEXT_STAGE : DriftMarking.NONE;
    }

    /**
     * @param version     the version the component runs on the stage, null if it runs none
     * @param development whether the stage is a development stage, which is not compared
     */
    public record Stage(VersionNumber version, boolean development) {
    }
}
