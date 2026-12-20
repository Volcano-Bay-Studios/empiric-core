package xyz.volcanobay.empiric.core.circuit;

/**
 * An input or output on a node type. Links join ports of the same kind, and {@link #ANY} joins anything.
 */
public record CircuitPort(String id, String label, String kind, String toggle) {

    public static final String ANY = "any";

    public CircuitPort(String id, String label, String kind) {
        this(id, label, kind, null);
    }

    /**
     * A port a node only has while its toggle setting is on, such as a setting that can be fed by a link instead.
     */
    public static CircuitPort optional(String id, String label, String kind, String toggle) {
        return new CircuitPort(id, label, kind, toggle);
    }

    public boolean shownOn(CircuitNode node) {
        return toggle == null || node != null && node.bool(toggle, false);
    }

    public static CircuitPort of(String id, String kind) {
        return new CircuitPort(id, id, kind);
    }

    public boolean accepts(CircuitPort other) {
        return kind.equals(ANY) || other.kind.equals(ANY) || kind.equals(other.kind);
    }
}
