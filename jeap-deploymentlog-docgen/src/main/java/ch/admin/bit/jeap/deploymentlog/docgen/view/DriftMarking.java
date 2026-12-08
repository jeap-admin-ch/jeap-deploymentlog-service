package ch.admin.bit.jeap.deploymentlog.docgen.view;

/**
 * How the version a component runs on a stage relates to the stages after it - the coloured cells of the system page.
 */
public enum DriftMarking {
    /**
     * Every non-development stage runs the same version.
     */
    CONSISTENT,
    /**
     * The next stage runs a lower version than this one.
     */
    LOWER_NEXT_STAGE,
    /**
     * This stage runs a version, the next one none.
     */
    MISSING_NEXT_STAGE,
    /**
     * None of the above, or a development stage, which is not compared.
     */
    NONE
}
