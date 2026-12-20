package xyz.volcanobay.empiric.core.circuit;

/**
 * How much work a run may do: node evaluations and how deep {@code call}s may nest. One budget is shared by a run and
 * the calls inside it, and a host can share one across all of an owner's runs in a tick. When it runs out, the rest of
 * the run is skipped and {@link #exhausted()} turns true.
 */
public final class CircuitBudget {

    public static final int DEFAULT_STEPS = 4096;
    public static final int DEFAULT_DEPTH = 8;

    private int steps;
    private final int maxDepth;
    private boolean exhausted;

    public CircuitBudget(int steps, int maxDepth) {
        this.steps = steps;
        this.maxDepth = maxDepth;
    }

    public static CircuitBudget standard() {
        return new CircuitBudget(DEFAULT_STEPS, DEFAULT_DEPTH);
    }

    boolean spend() {
        if (steps <= 0) {
            exhausted = true;
            return false;
        }
        steps--;
        return true;
    }

    int maxDepth() {
        return maxDepth;
    }

    public int stepsLeft() {
        return steps;
    }

    public boolean exhausted() {
        return exhausted;
    }
}
