package xyz.volcanobay.empiric.core.data.value;

import xyz.volcanobay.empiric.core.data.DataException;
import xyz.volcanobay.empiric.core.data.tree.DataNode;

import java.util.Locale;
import java.util.random.RandomGenerator;

/**
 * A probability from 0 to 1.
 *
 * <p>In data it reads from a number such as {@code 0.25}, a percentage {@code "25%"}, a fraction {@code "1/4"}, and
 * {@code true} or {@code false} for 1 and 0.
 */
public record Chance(double value) {

    public static final Chance ALWAYS = new Chance(1);
    public static final Chance NEVER = new Chance(0);

    public Chance {
        if (!(value >= 0 && value <= 1)) {
            throw new DataException("A chance must be between 0 and 1 but was " + value);
        }
    }

    public boolean test(RandomGenerator random) {
        return random.nextDouble() < value;
    }

    static Chance parse(DataNode node) {
        switch (node.kind()) {
            case NUMBER -> {
                return new Chance(node.asNumber().doubleValue());
            }
            case BOOLEAN -> {
                return (Boolean) node.rawValue() ? ALWAYS : NEVER;
            }
            case STRING -> {
                return parse(node.asString());
            }
            default -> throw new DataException("Expected a chance but found " + node);
        }
    }

    static Chance parse(String text) {
        String clean = text.trim().toLowerCase(Locale.ROOT);
        if (clean.equals("true")) {
            return ALWAYS;
        }
        if (clean.equals("false")) {
            return NEVER;
        }
        if (clean.endsWith("%")) {
            return new Chance(Values.parseDouble(clean.substring(0, clean.length() - 1)) / 100);
        }
        int slash = clean.indexOf('/');
        if (slash >= 0) {
            double divisor = Values.parseDouble(clean.substring(slash + 1));
            if (divisor == 0) {
                throw new DataException("A fraction can't divide by zero: \"" + text + "\"");
            }
            return new Chance(Values.parseDouble(clean.substring(0, slash)) / divisor);
        }
        return new Chance(Values.parseDouble(clean));
    }
}
