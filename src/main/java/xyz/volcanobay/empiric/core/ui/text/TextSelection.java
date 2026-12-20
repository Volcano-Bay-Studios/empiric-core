package xyz.volcanobay.empiric.core.ui.text;

/**
 * A caret and an anchor, both offsets into a {@link StyledText}. When they are equal there is no selection.
 */
public final class TextSelection {

    private int anchor;
    private int caret;

    public int anchor() {
        return anchor;
    }

    public int caret() {
        return caret;
    }

    public int start() {
        return Math.min(anchor, caret);
    }

    public int end() {
        return Math.max(anchor, caret);
    }

    public boolean isEmpty() {
        return anchor == caret;
    }

    public void set(int anchor, int caret) {
        this.anchor = anchor;
        this.caret = caret;
    }

    public void place(int offset) {
        set(offset, offset);
    }

    public void extend(int offset) {
        caret = offset;
    }

    public void clamp(int length) {
        anchor = Math.max(0, Math.min(length, anchor));
        caret = Math.max(0, Math.min(length, caret));
    }

    public void selectAll(StyledText text) {
        set(0, text.length());
    }

    /**
     * Selects the word around {@code offset}, or the run of spaces if it sits in one.
     */
    public void selectWord(StyledText text, int offset) {
        set(wordStart(text, offset), wordEnd(text, offset));
    }

    public void selectParagraph(StyledText text, int offset) {
        int paragraph = text.paragraphAt(offset);
        set(text.paragraphStart(paragraph), text.paragraphEnd(paragraph));
    }

    public static int wordStart(StyledText text, int offset) {
        int start = Math.min(offset, text.length());
        boolean space = start < text.length() && text.charAt(start) == ' ';
        while (start > 0 && text.charAt(start - 1) != '\n' && (text.charAt(start - 1) == ' ') == space) {
            start--;
        }
        return start;
    }

    public static int wordEnd(StyledText text, int offset) {
        int end = Math.min(offset, text.length());
        boolean space = end < text.length() && text.charAt(end) == ' ';
        while (end < text.length() && text.charAt(end) != '\n' && (text.charAt(end) == ' ') == space) {
            end++;
        }
        return end;
    }

    /**
     * The offset the caret reaches moving by a word: past the next word going right, to the start of the previous one
     * going left.
     */
    public static int moveWord(StyledText text, int offset, int direction) {
        int at = offset;
        if (direction > 0) {
            while (at < text.length() && text.charAt(at) == ' ') {
                at++;
            }
            return wordEnd(text, at);
        }
        while (at > 0 && text.charAt(at - 1) == ' ') {
            at--;
        }
        if (at == 0) {
            return 0;
        }
        if (text.charAt(at - 1) == '\n') {
            return at - 1;
        }
        return wordStart(text, at - 1);
    }
}
