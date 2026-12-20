package xyz.volcanobay.empiric.core.data.value;

import xyz.volcanobay.empiric.core.data.DataException;
import xyz.volcanobay.empiric.core.data.tree.DataNode;

import java.util.List;
import java.util.Locale;
import java.util.random.RandomGenerator;

/**
 * An inclusive range of ints. A side that is {@link Integer#MIN_VALUE} or {@link Integer#MAX_VALUE} is open.
 *
 * <p>In data it reads from a number for exactly that value, {@code [1, 5]}, {@code {"min": 1, "max": 5}} with either
 * side optional, and the strings {@code "1..5"}, {@code "3.."}, {@code "..5"}, {@code "*"} and {@code "any"}.
 */
public record IntRange(int min, int max) {

    public static final IntRange ANY = new IntRange(Integer.MIN_VALUE, Integer.MAX_VALUE);

    public IntRange {
        if (min > max) {
            throw new DataException("Range minimum " + min + " is greater than maximum " + max);
        }
    }

    public static IntRange exactly(int value) {
        return new IntRange(value, value);
    }

    public static IntRange atLeast(int min) {
        return new IntRange(min, Integer.MAX_VALUE);
    }

    public static IntRange atMost(int max) {
        return new IntRange(Integer.MIN_VALUE, max);
    }

    public boolean contains(int value) {
        return value >= min && value <= max;
    }

    public int clamp(int value) {
        return Math.max(min, Math.min(max, value));
    }

    public boolean isAny() {
        return min == Integer.MIN_VALUE && max == Integer.MAX_VALUE;
    }

    /**
     * A random value in the range, both ends included.
     */
    public int random(RandomGenerator random) {
        if (min == max) {
            return min;
        }
        return (int) random.nextLong(min, (long) max + 1);
    }

    static IntRange parse(DataNode node) {
        switch (node.kind()) {
            case NUMBER -> {
                return exactly(Values.intOf(node));
            }
            case STRING -> {
                return parse(node.asString());
            }
            case ARRAY -> {
                List<DataNode> elements = node.elements();
                if (elements.size() == 1) {
                    return exactly(Values.intOf(elements.get(0)));
                }
                if (elements.size() != 2) {
                    throw new DataException("A range array needs 2 numbers but found " + node);
                }
                return new IntRange(side(elements.get(0), Integer.MIN_VALUE), side(elements.get(1), Integer.MAX_VALUE));
            }
            case OBJECT -> {
                return new IntRange(side(node.get("min"), Integer.MIN_VALUE), side(node.get("max"), Integer.MAX_VALUE));
            }
            default -> throw new DataException("Expected a range but found " + node);
        }
    }

    static IntRange parse(String text) {
        String clean = text.trim().toLowerCase(Locale.ROOT);
        if (clean.equals("*") || clean.equals("any")) {
            return ANY;
        }
        int dots = clean.indexOf("..");
        if (dots < 0) {
            return exactly(Values.parseInt(clean));
        }
        String low = clean.substring(0, dots).trim();
        String high = clean.substring(dots + 2).trim();
        return new IntRange(low.isEmpty() ? Integer.MIN_VALUE : Values.parseInt(low), high.isEmpty() ? Integer.MAX_VALUE : Values.parseInt(high));
    }

    private static int side(DataNode node, int open) {
        if (Values.isOpen(node)) {
            return open;
        }
        if (node.kind() == DataNode.Kind.STRING && (node.asString().isBlank() || node.asString().equals("*"))) {
            return open;
        }
        return Values.intOf(node);
    }

    DataNode toNode() {
        if (min == max) {
            return DataNode.of(min);
        }
        DataNode object = DataNode.object();
        if (min != Integer.MIN_VALUE) {
            object.put("min", DataNode.of(min));
        }
        if (max != Integer.MAX_VALUE) {
            object.put("max", DataNode.of(max));
        }
        return object;
    }
}
