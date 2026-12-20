package xyz.volcanobay.empiric.core.system;

/**
 * Names for the phases of {@link EmpiricSystem#phase()}. A platform may run any other string as a phase too.
 */
public final class SystemPhase {

    /**
     * Runs before the behavior loop on platforms that have one.
     */
    public static final String DEFAULT = "default";

    public static final String LATE = "late";

    private SystemPhase() {
    }
}
