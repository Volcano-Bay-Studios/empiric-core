package xyz.volcanobay.empiric.core.circuit;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The kinds of value that flow through circuit ports, by id, and how loose values turn into the plain ones. Core knows
 * pulses, booleans, numbers, text and records. A game adds its own, such as vectors or references to things, with
 * {@link #register}.
 */
public final class CircuitKinds {

    public static final String PULSE = "pulse";
    public static final String BOOL = "bool";
    public static final String NUMBER = "number";
    public static final String TEXT = "text";
    public static final String RECORD = "record";

    private static final Map<String, Kind> KINDS = new ConcurrentHashMap<>();

    /**
     * A kind of value: the Java type its values have and the value an output of this kind starts with, which may be
     * null.
     */
    public record Kind(String id, Class<?> type, Object initial) {
    }

    static {
        register(PULSE, Boolean.class, Boolean.FALSE);
        register(BOOL, Boolean.class, Boolean.FALSE);
        register(NUMBER, Double.class, 0.0);
        register(TEXT, String.class, "");
        register(RECORD, CircuitRecord.class, null);
    }

    private CircuitKinds() {
    }

    public static void register(String id, Class<?> type, Object initial) {
        KINDS.put(id, new Kind(id, type, initial));
    }

    /**
     * The kind with this id, or null.
     */
    public static Kind kind(String id) {
        return KINDS.get(id);
    }

    /**
     * The first registered kind whose values are of this Java type, boxed types included, or null.
     */
    public static Kind of(Class<?> type) {
        Class<?> boxed = box(type);
        if (boxed == Boolean.class) {
            return KINDS.get(BOOL);
        }
        if (Number.class.isAssignableFrom(boxed)) {
            return KINDS.get(NUMBER);
        }
        for (Kind kind : KINDS.values()) {
            if (kind.type().isAssignableFrom(boxed) && !kind.id().equals(PULSE)) {
                return kind;
            }
        }
        return null;
    }

    /**
     * The value an output of this kind has before its node sets it.
     */
    public static Object initial(String id) {
        Kind kind = KINDS.get(id);
        return kind == null ? null : kind.initial();
    }

    /**
     * @return The value as a boolean, where a number is true unless it is 0 and text is true if it is "true"
     */
    public static boolean asBool(Object value) {
        if (value instanceof Boolean flag) {
            return flag;
        }
        if (value instanceof Number number) {
            return number.doubleValue() != 0;
        }
        return value instanceof String text && Boolean.parseBoolean(text.trim());
    }

    /**
     * @return The value as a number, where true is 1, false is 0 and text that isn't a number is {@code fallback}
     */
    public static double asNumber(Object value, double fallback) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value instanceof Boolean flag) {
            return flag ? 1 : 0;
        }
        if (value instanceof String text) {
            try {
                return Double.parseDouble(text.trim());
            } catch (NumberFormatException e) {
                return fallback;
            }
        }
        return fallback;
    }

    /**
     * @return The value as text, where a whole number has no decimal point
     */
    public static String asText(Object value) {
        if (value instanceof Number number) {
            double d = number.doubleValue();
            return d == Math.rint(d) && Math.abs(d) < 1.0E15 ? String.valueOf((long) d) : String.valueOf(d);
        }
        return value == null ? "" : String.valueOf(value);
    }

    private static Class<?> box(Class<?> type) {
        if (!type.isPrimitive()) {
            return type;
        }
        if (type == boolean.class) {
            return Boolean.class;
        }
        if (type == void.class) {
            return Void.class;
        }
        return type == char.class ? Character.class : Number.class;
    }
}
