package xyz.volcanobay.empiric.core.sound.music;

import xyz.volcanobay.empiric.core.data.tree.DataNode;
import xyz.volcanobay.empiric.core.data.value.DataObject;

import java.util.function.ToDoubleFunction;

/**
 * A condition on one game state, as the editor shows it. In a song it is stored as {@code above}, {@code below} and
 * {@code outside} objects. A value between two limits is an {@code above} and a {@code below} on the same state.
 *
 * @param state the state's name, or empty for no condition
 * @param kind how the value is compared
 * @param low the lower limit, used by every kind except {@link Kind#BELOW}
 * @param high the upper limit, used by every kind except {@link Kind#ABOVE}
 */
public record StateRule(String state, Kind kind, double low, double high) {

    /** How a state's value is compared with the limits. */
    public enum Kind {
        ABOVE, BELOW, BETWEEN, OUTSIDE
    }

    /** No condition. */
    public static final StateRule NONE = new StateRule("", Kind.ABOVE, 0.25, 0.75);

    private static final double DEFAULT_WIDTH = 0.25;

    /** Reads the first condition out of stored objects. */
    public static StateRule read(DataObject above, DataObject below, DataObject outside) {
        if (!outside.keys().isEmpty()) {
            String state = outside.keys().iterator().next();
            DataObject limits = outside.getObject(state);
            return new StateRule(state, Kind.OUTSIDE, limits.getDouble("low", 0.25), limits.getDouble("high", 0.75));
        }
        if (!above.keys().isEmpty()) {
            String state = above.keys().iterator().next();
            double low = above.getDouble(state, 0.5);
            if (below.has(state)) {
                return new StateRule(state, Kind.BETWEEN, low, below.getDouble(state, 1));
            }
            return new StateRule(state, Kind.ABOVE, low, Math.min(1, low + DEFAULT_WIDTH));
        }
        if (!below.keys().isEmpty()) {
            String state = below.keys().iterator().next();
            double high = below.getDouble(state, 0.5);
            return new StateRule(state, Kind.BELOW, Math.max(0, high - DEFAULT_WIDTH), high);
        }
        return NONE;
    }

    /** The stored {@code above} object. */
    public DataObject above() {
        if (state.isEmpty() || kind != Kind.ABOVE && kind != Kind.BETWEEN) {
            return DataObject.EMPTY;
        }
        return single(kind == Kind.BETWEEN ? Math.min(low, high) : low);
    }

    /** The stored {@code below} object. */
    public DataObject below() {
        if (state.isEmpty() || kind != Kind.BELOW && kind != Kind.BETWEEN) {
            return DataObject.EMPTY;
        }
        return single(kind == Kind.BETWEEN ? Math.max(low, high) : high);
    }

    /** The stored {@code outside} object. */
    public DataObject outside() {
        if (state.isEmpty() || kind != Kind.OUTSIDE) {
            return DataObject.EMPTY;
        }
        DataNode limits = DataNode.object();
        limits.put("low", DataNode.of(Math.min(low, high)));
        limits.put("high", DataNode.of(Math.max(low, high)));
        DataNode node = DataNode.object();
        node.put(state, limits);
        return DataObject.of(node);
    }

    private DataObject single(double value) {
        DataNode node = DataNode.object();
        node.put(state, DataNode.of(value));
        return DataObject.of(node);
    }

    /**
     * Whether stored conditions all hold.
     *
     * @param value gives a state's current value by name
     */
    public static boolean holds(DataObject above, DataObject below, DataObject outside, ToDoubleFunction<String> value) {
        for (String name : above.keys()) {
            if (value.applyAsDouble(name) <= above.getDouble(name, 0)) {
                return false;
            }
        }
        for (String name : below.keys()) {
            if (value.applyAsDouble(name) >= below.getDouble(name, 0)) {
                return false;
            }
        }
        for (String name : outside.keys()) {
            DataObject limits = outside.getObject(name);
            double current = value.applyAsDouble(name);
            if (current >= limits.getDouble("low", 0) && current <= limits.getDouble("high", 1)) {
                return false;
            }
        }
        return true;
    }

    /** A short description for the timeline, or an empty string if there is no condition. */
    public String describe() {
        if (state.isEmpty()) {
            return "";
        }
        return switch (kind) {
            case ABOVE -> "only if " + state + " > " + format(low);
            case BELOW -> "only if " + state + " < " + format(high);
            case BETWEEN -> "only if " + state + " in " + format(Math.min(low, high)) + " to " + format(Math.max(low, high));
            case OUTSIDE -> "only if " + state + " not in " + format(Math.min(low, high)) + " to " + format(Math.max(low, high));
        };
    }

    private static String format(double value) {
        return String.valueOf(Math.round(value * 100) / 100.0);
    }
}
