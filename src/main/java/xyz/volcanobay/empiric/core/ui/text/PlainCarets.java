package xyz.volcanobay.empiric.core.ui.text;

/**
 * Caret moves through plain text, by code point so a caret never lands inside a surrogate pair. A word is a run of
 * characters that aren't whitespace. {@link TextSelection} has the rich text versions, which also stop at line breaks.
 */
public final class PlainCarets {

    private PlainCarets() {
    }

    /**
     * The offset clamped into the text and moved off the second half of a surrogate pair.
     */
    public static int clamp(String text, int offset) {
        int clamped = Math.max(0, Math.min(text.length(), offset));
        if (clamped > 0 && clamped < text.length() && Character.isLowSurrogate(text.charAt(clamped)) && Character.isHighSurrogate(text.charAt(clamped - 1))) {
            clamped--;
        }
        return clamped;
    }

    /**
     * The offset one code point back, or 0.
     */
    public static int previous(String text, int offset) {
        return offset <= 0 ? 0 : text.offsetByCodePoints(offset, -1);
    }

    /**
     * The offset one code point on, or the end.
     */
    public static int next(String text, int offset) {
        return offset >= text.length() ? text.length() : text.offsetByCodePoints(offset, 1);
    }

    /**
     * The start of the word before the offset, skipping whitespace first.
     */
    public static int wordLeft(String text, int offset) {
        int at = offset;
        while (at > 0 && Character.isWhitespace(text.codePointBefore(at))) {
            at = previous(text, at);
        }
        while (at > 0 && !Character.isWhitespace(text.codePointBefore(at))) {
            at = previous(text, at);
        }
        return at;
    }

    /**
     * The end of the word after the offset, skipping whitespace first.
     */
    public static int wordRight(String text, int offset) {
        int at = offset;
        while (at < text.length() && Character.isWhitespace(text.codePointAt(at))) {
            at = next(text, at);
        }
        while (at < text.length() && !Character.isWhitespace(text.codePointAt(at))) {
            at = next(text, at);
        }
        return at;
    }
}
