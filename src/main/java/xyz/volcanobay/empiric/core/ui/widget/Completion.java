package xyz.volcanobay.empiric.core.ui.widget;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Autocomplete support for {@link TextField} and {@link TextArea}.
 */
public final class Completion {

    public static final int MAX_RESULTS = 200;

    private Completion() {
    }

    /**
     * One entry in the suggestion list. Accepting it replaces the current token with {@code insert}.
     *
     * @param label  the text shown in the list
     * @param insert the text that replaces the token
     * @param detail optional dimmed text shown at the right of the row, or null
     * @param icon   optional theme sprite key drawn before the label, or null
     */
    public record Suggestion(String label, String insert, String detail, String icon) {

        public static Suggestion of(String value) {
            return new Suggestion(value, value, null, null);
        }
    }

    /**
     * Produces suggestions for the text around a cursor.
     */
    public interface Completer {

        /**
         * @param text   the whole text of the field
         * @param cursor the cursor position in {@code text}
         * @return the suggestions in display order, empty for none
         */
        List<Suggestion> complete(String text, int cursor);
    }

    private record Scored<T>(int rank, String key, T value) {
    }

    /**
     * The index where the token before the cursor starts. A token is a run of characters that are not whitespace,
     * commas, quotes, brackets or braces.
     */
    public static int tokenStart(String text, int cursor) {
        int index = Math.max(0, Math.min(cursor, text.length()));
        while (index > 0 && !isDelimiter(text.charAt(index - 1))) {
            index--;
        }
        return index;
    }

    private static boolean isDelimiter(char character) {
        if (Character.isWhitespace(character)) {
            return true;
        }
        return switch (character) {
            case ',', '"', '\'', '[', ']', '{', '}', '(', ')' -> true;
            default -> false;
        };
    }

    /**
     * A completer that suggests the values matching the token before the cursor, best matches first. A leading
     * {@code #} on the token is ignored. At most 200 values are returned.
     */
    public static Completer of(Supplier<Collection<String>> values) {
        return (text, cursor) -> {
            int end = Math.max(0, Math.min(cursor, text.length()));
            String token = text.substring(tokenStart(text, end), end);
            String query = token.startsWith("#") ? token.substring(1) : token;
            return match(query, values.get(), value -> value, Suggestion::of);
        };
    }

    /**
     * The values whose key matches {@code query}, best matches first, turned into suggestions with {@code make}. Ties
     * go to the shorter key and then to key order. At most {@link #MAX_RESULTS} suggestions are returned.
     */
    public static <T> List<Suggestion> match(String query, Iterable<T> values, Function<T, String> key, Function<T, Suggestion> make) {
        List<Scored<T>> scored = new ArrayList<>();
        for (T value : values) {
            String text = key.apply(value);
            int rank = rank(text, query);
            if (rank >= 0) {
                scored.add(new Scored<>(rank, text, value));
            }
        }
        scored.sort(Comparator.comparingInt((Scored<T> entry) -> entry.rank())
                .thenComparingInt(entry -> entry.key().length())
                .thenComparing(Scored::key));
        List<Suggestion> result = new ArrayList<>();
        for (Scored<T> entry : scored) {
            if (result.size() >= MAX_RESULTS) {
                break;
            }
            result.add(make.apply(entry.value()));
        }
        return result;
    }

    /**
     * How well a candidate matches a query, ignoring case. Returns -1 for no match, otherwise a lower number is a better
     * match. The order is exact, prefix, prefix of the part after a colon, substring and then letters in order. An empty
     * query matches everything equally.
     */
    public static int rank(String candidate, String query) {
        if (query.isEmpty()) {
            return 0;
        }
        String lower = candidate.toLowerCase(Locale.ROOT);
        String needle = query.toLowerCase(Locale.ROOT);
        if (lower.equals(needle)) {
            return 0;
        }
        if (lower.startsWith(needle)) {
            return 1;
        }
        int colon = lower.indexOf(':');
        if (colon >= 0 && lower.startsWith(needle, colon + 1)) {
            return 2;
        }
        if (lower.contains(needle)) {
            return 3;
        }
        int position = 0;
        for (int i = 0; i < lower.length() && position < needle.length(); i++) {
            if (lower.charAt(i) == needle.charAt(position)) {
                position++;
            }
        }
        return position == needle.length() ? 4 : -1;
    }
}
