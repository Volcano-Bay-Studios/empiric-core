package xyz.volcanobay.empiric.core.data.value;

import xyz.volcanobay.empiric.core.data.DataException;
import xyz.volcanobay.empiric.core.data.tree.DataNode;

import java.util.List;
import java.util.Locale;
import java.util.random.RandomGenerator;

/**
 * An inclusive range of doubles. An open side is negative or positive infinity.
 *
 * <p>In data it reads from a number for exactly that value, {@code [1, 5.5]}, {@code {"min": 1, "max": 5}} with either
 * side optional, and the strings {@code "1..5.5"}, {@code "3.."}, {@code "..5"}, {@code "*"} and {@code "any"}.
 */
public record DoubleRange(double min, double max) {

    public static final DoubleRange ANY = new DoubleRange(Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY);

    public DoubleRange {
        if (min > max || Double.isNaN(min) || Double.isNaN(max)) {
            throw new DataException("Range minimum " + min + " is greater than maximum " + max);
        }
    }

    public static DoubleRange exactly(double value) {
        return new DoubleRange(value, value);
    }

    public static DoubleRange atLeast(double min) {
        return new DoubleRange(min, Double.POSITIVE_INFINITY);
    }

    public static DoubleRange atMost(double max) {
        return new DoubleRange(Double.NEGATIVE_INFINITY, max);
    }

    public boolean contains(double value) {
        return value >= min && value <= max;
    }

    public double clamp(double value) {
        return Math.max(min, Math.min(max, value));
    }

    public boolean isAny() {
        return min == Double.NEGATIVE_INFINITY && max == Double.POSITIVE_INFINITY;
    }

    /**
     * A random value from {@code min} up to but not including {@code max}, or {@code min} when both are equal.
     *
     * @throws IllegalStateException if a side is open
     */
    public double random(RandomGenerator random) {
        if (min == max) {
            return min;
        }
        if (Double.isInfinite(min) || Double.isInfinite(max)) {
            throw new IllegalStateException("An open range has no random value");
        }
        return random.nextDouble(min, max);
    }

    static DoubleRange parse(DataNode node) {
        switch (node.kind()) {
            case NUMBER -> {
                return exactly(node.asNumber().doubleValue());
            }
            case STRING -> {
                return parse(node.asString());
            }
            case ARRAY -> {
                List<DataNode> elements = node.elements();
                if (elements.size() == 1) {
                    return exactly(elements.get(0).asNumber().doubleValue());
                }
                if (elements.size() != 2) {
                    throw new DataException("A range array needs 2 numbers but found " + node);
                }
                return new DoubleRange(side(elements.get(0), Double.NEGATIVE_INFINITY), side(elements.get(1), Double.POSITIVE_INFINITY));
            }
            case OBJECT -> {
                return new DoubleRange(side(node.get("min"), Double.NEGATIVE_INFINITY), side(node.get("max"), Double.POSITIVE_INFINITY));
            }
            default -> throw new DataException("Expected a range but found " + node);
        }
    }

    static DoubleRange parse(String text) {
        String clean = text.trim().toLowerCase(Locale.ROOT);
        if (clean.equals("*") || clean.equals("any")) {
            return ANY;
        }
        int dots = clean.indexOf("..");
        if (dots < 0) {
            return exactly(Values.parseDouble(clean));
        }
        String low = clean.substring(0, dots).trim();
        String high = clean.substring(dots + 2).trim();
        return new DoubleRange(low.isEmpty() ? Double.NEGATIVE_INFINITY : Values.parseDouble(low), high.isEmpty() ? Double.POSITIVE_INFINITY : Values.parseDouble(high));
    }

    private static double side(DataNode node, double open) {
        if (Values.isOpen(node)) {
            return open;
        }
        if (node.kind() == DataNode.Kind.STRING && (node.asString().isBlank() || node.asString().equals("*"))) {
            return open;
        }
        return node.asNumber().doubleValue();
    }

    DataNode toNode() {
        if (min == max) {
            return DataNode.of(min);
        }
        DataNode object = DataNode.object();
        if (min != Double.NEGATIVE_INFINITY) {
            object.put("min", DataNode.of(min));
        }
        if (max != Double.POSITIVE_INFINITY) {
            object.put("max", DataNode.of(max));
        }
        return object;
    }
}
