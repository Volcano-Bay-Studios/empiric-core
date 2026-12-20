package xyz.volcanobay.empiric.core.data.value;

import xyz.volcanobay.empiric.core.data.DataException;
import xyz.volcanobay.empiric.core.data.tree.DataNode;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A game duration in ticks. For wall clock durations use {@link java.time.Duration}.
 *
 * <p>In data it reads from a number of ticks, or a string such as {@code "20t"}, {@code "5s"}, {@code "1.5s"},
 * {@code "2m"}, {@code "1h"} and {@code "1m30s"}. A bare number in a string counts as ticks.
 */
public record Ticks(long ticks) {

    private static final Pattern PART = Pattern.compile("(\\d+(?:\\.\\d+)?)([thms])");

    public static Ticks ofSeconds(double seconds) {
        return new Ticks(Math.round(seconds * 20));
    }

    public double seconds() {
        return (double) ticks / 20;
    }

    static Ticks parse(DataNode node) {
        switch (node.kind()) {
            case NUMBER -> {
                return new Ticks(Math.round(node.asNumber().doubleValue()));
            }
            case STRING -> {
                return parse(node.asString());
            }
            default -> throw new DataException("Expected a duration but found " + node);
        }
    }

    static Ticks parse(String text) {
        String clean = text.trim().toLowerCase(Locale.ROOT).replace("_", "").replace(" ", "");
        if (clean.isEmpty()) {
            throw new DataException("Expected a duration but found \"" + text + "\"");
        }
        if (Character.isDigit(clean.charAt(clean.length() - 1)) || clean.charAt(clean.length() - 1) == '.') {
            return new Ticks(Math.round(Values.parseDouble(clean)));
        }
        Matcher matcher = PART.matcher(clean);
        double total = 0;
        int end = 0;
        while (matcher.find()) {
            if (matcher.start() != end) {
                throw new DataException("Can't read the duration \"" + text + "\", use forms like 20t, 5s, 2m or 1m30s");
            }
            end = matcher.end();
            total += Double.parseDouble(matcher.group(1)) * unit(matcher.group(2).charAt(0));
        }
        if (end != clean.length()) {
            throw new DataException("Can't read the duration \"" + text + "\", use forms like 20t, 5s, 2m or 1m30s");
        }
        return new Ticks(Math.round(total));
    }

    private static int unit(char suffix) {
        return switch (suffix) {
            case 's' -> 20;
            case 'm' -> 20 * 60;
            case 'h' -> 20 * 3600;
            default -> 1;
        };
    }
}
