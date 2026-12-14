package ch.admin.bit.jeap.deploymentlog.domain.exception;

import java.util.List;

/**
 * No system has exactly the name asked for, and several have it ignoring case: which one is meant cannot be decided.
 */
public class AmbiguousSystemNameException extends RuntimeException {

    private final List<String> candidates;

    public AmbiguousSystemNameException(String name, List<String> candidates) {
        super("The system name '%s' matches several systems ignoring case (%s), and none exactly"
                .formatted(name, String.join(", ", candidates)));
        this.candidates = List.copyOf(candidates);
    }

    /**
     * @return the names of the systems that match ignoring case
     */
    public List<String> getCandidates() {
        return candidates;
    }
}
