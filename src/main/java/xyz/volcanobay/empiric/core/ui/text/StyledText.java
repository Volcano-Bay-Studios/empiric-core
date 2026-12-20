package xyz.volcanobay.empiric.core.ui.text;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Text with a style per character and an alignment per paragraph (a paragraph ends at a newline). Styles are bit flags
 * and a color index, where {@link #NO_COLOR} means the widget's default. Editing keeps the styles of the text around it.
 */
public final class StyledText {

    public static final int BOLD = 1;
    public static final int ITALIC = 2;
    public static final int UNDERLINE = 4;
    public static final int STRIKE = 8;
    public static final int NO_COLOR = -1;

    public static final int PARAGRAPH = 0;
    public static final int HEADING_1 = 1;
    public static final int HEADING_2 = 2;
    public static final int HEADING_3 = 3;
    public static final int BULLET = 4;
    public static final int NUMBERED = 5;
    public static final int QUOTE = 6;
    public static final int RULE = 7;

    public record Run(int start, int end, int style, int color) {
    }

    /**
     * The piece prefixed with Minecraft formatting codes for its style, which the game font draws and measures.
     */
    public static String format(String piece, int style) {
        if (style == 0) {
            return piece;
        }
        StringBuilder out = new StringBuilder();
        if ((style & BOLD) != 0) {
            out.append("§l");
        }
        if ((style & ITALIC) != 0) {
            out.append("§o");
        }
        if ((style & UNDERLINE) != 0) {
            out.append("§n");
        }
        if ((style & STRIKE) != 0) {
            out.append("§m");
        }
        return out.append(piece).toString();
    }

    private StringBuilder text = new StringBuilder();
    private int[] styles = new int[0];
    private int[] colors = new int[0];
    private final List<TextAlign> aligns = new ArrayList<>(List.of(TextAlign.LEFT));
    private final List<Integer> kinds = new ArrayList<>(List.of(PARAGRAPH));
    private final List<Integer> pins = new ArrayList<>(List.of(-1));

    public StyledText() {
    }

    public StyledText(String text) {
        replace(0, 0, text, 0, NO_COLOR);
    }

    public StyledText copy() {
        StyledText copy = new StyledText();
        copy.text = new StringBuilder(text);
        copy.styles = styles.clone();
        copy.colors = colors.clone();
        copy.aligns.clear();
        copy.aligns.addAll(aligns);
        copy.kinds.clear();
        copy.kinds.addAll(kinds);
        copy.pins.clear();
        copy.pins.addAll(pins);
        return copy;
    }

    public String text() {
        return text.toString();
    }

    public int length() {
        return text.length();
    }

    public char charAt(int offset) {
        return text.charAt(offset);
    }

    public String substring(int start, int end) {
        return text.substring(start, end);
    }

    public int style(int offset) {
        return styles[offset];
    }

    public int color(int offset) {
        return colors[offset];
    }

    public int paragraphCount() {
        return aligns.size();
    }

    /**
     * The paragraph that holds {@code offset}. An offset right after a newline belongs to the next paragraph.
     */
    public int paragraphAt(int offset) {
        int paragraph = 0;
        for (int i = 0; i < offset; i++) {
            if (text.charAt(i) == '\n') {
                paragraph++;
            }
        }
        return paragraph;
    }

    public int paragraphStart(int paragraph) {
        int found = 0;
        for (int i = 0; i < text.length() && found < paragraph; i++) {
            if (text.charAt(i) == '\n') {
                found++;
                if (found == paragraph) {
                    return i + 1;
                }
            }
        }
        return found == paragraph ? 0 : text.length();
    }

    public int paragraphEnd(int paragraph) {
        int end = paragraphStart(paragraph);
        while (end < text.length() && text.charAt(end) != '\n') {
            end++;
        }
        return end;
    }

    public TextAlign align(int paragraph) {
        return aligns.get(Math.max(0, Math.min(aligns.size() - 1, paragraph)));
    }

    public void align(int paragraph, TextAlign align) {
        aligns.set(paragraph, align);
    }

    /**
     * What kind of block a paragraph is: plain, a heading, a list item, a quote or a rule.
     */
    public int kind(int paragraph) {
        return kinds.get(Math.max(0, Math.min(kinds.size() - 1, paragraph)));
    }

    public void kind(int paragraph, int kind) {
        kinds.set(paragraph, kind);
    }

    /**
     * The page a paragraph is pinned to, or -1. A pinned paragraph starts at the top of that page unless the text before
     * it already runs onto it, so earlier edits only push it down once they actually reach its page.
     */
    public int pin(int paragraph) {
        return pins.get(Math.max(0, Math.min(pins.size() - 1, paragraph)));
    }

    public void pin(int paragraph, int page) {
        pins.set(paragraph, page);
    }

    /**
     * Replaces {@code [start, end)} with {@code inserted}, in the given style. Inserted newlines copy the alignment of
     * the paragraph they split, and removed newlines drop the paragraphs they joined.
     */
    public void replace(int start, int end, String inserted, int style, int color) {
        if (start < 0 || end < start || end > text.length()) {
            throw new IndexOutOfBoundsException("replace " + start + ".." + end + " in length " + text.length());
        }
        int paragraph = paragraphAt(start);
        for (int i = start; i < end; i++) {
            if (text.charAt(i) == '\n') {
                aligns.remove(paragraph + 1);
                kinds.remove(paragraph + 1);
                pins.remove(paragraph + 1);
            }
        }
        TextAlign here = aligns.get(paragraph);
        int hereKind = kinds.get(paragraph);
        int added = 0;
        for (int i = 0; i < inserted.length(); i++) {
            if (inserted.charAt(i) == '\n') {
                added++;
                aligns.add(paragraph + added, here);
                kinds.add(paragraph + added, hereKind);
                pins.add(paragraph + added, -1);
            }
        }
        int length = text.length() - (end - start) + inserted.length();
        int[] newStyles = new int[length];
        int[] newColors = new int[length];
        System.arraycopy(styles, 0, newStyles, 0, start);
        System.arraycopy(colors, 0, newColors, 0, start);
        Arrays.fill(newStyles, start, start + inserted.length(), style);
        Arrays.fill(newColors, start, start + inserted.length(), color);
        System.arraycopy(styles, end, newStyles, start + inserted.length(), styles.length - end);
        System.arraycopy(colors, end, newColors, start + inserted.length(), colors.length - end);
        text.replace(start, end, inserted);
        styles = newStyles;
        colors = newColors;
    }

    /**
     * Replaces the range, and gives the inserted text the style of the character before it (or after it at the start).
     */
    public void type(int start, int end, String inserted) {
        int style = 0;
        int color = NO_COLOR;
        if (start > 0) {
            style = styles[start - 1];
            color = colors[start - 1];
        } else if (end < text.length()) {
            style = styles[end];
            color = colors[end];
        }
        replace(start, end, inserted, style, color);
    }

    /**
     * A copy of {@code [start, end)} with its styles, for pasting back with {@link #paste}.
     */
    public StyledText slice(int start, int end) {
        StyledText slice = new StyledText();
        slice.text = new StringBuilder(text.substring(start, end));
        slice.styles = Arrays.copyOfRange(styles, start, end);
        slice.colors = Arrays.copyOfRange(colors, start, end);
        int paragraph = paragraphAt(start);
        slice.aligns.clear();
        slice.kinds.clear();
        slice.pins.clear();
        int count = 1;
        for (int i = start; i < end; i++) {
            if (text.charAt(i) == '\n') {
                count++;
            }
        }
        for (int i = 0; i < count; i++) {
            slice.aligns.add(aligns.get(paragraph + i));
            slice.kinds.add(kinds.get(paragraph + i));
            slice.pins.add(-1);
        }
        return slice;
    }

    /**
     * Replaces {@code [start, end)} with another text, keeping its styles. Paragraphs it adds keep their alignment and kind.
     */
    public void paste(int start, int end, StyledText fragment) {
        int paragraph = paragraphAt(start);
        replace(start, end, fragment.text.toString(), 0, NO_COLOR);
        System.arraycopy(fragment.styles, 0, styles, start, fragment.styles.length);
        System.arraycopy(fragment.colors, 0, colors, start, fragment.colors.length);
        for (int i = 1; i < fragment.aligns.size(); i++) {
            aligns.set(paragraph + i, fragment.aligns.get(i));
            kinds.set(paragraph + i, fragment.kinds.get(i));
        }
    }

    /**
     * Turns style bits on or off for a range.
     */
    public void setStyle(int start, int end, int bits, boolean on) {
        for (int i = start; i < end; i++) {
            styles[i] = on ? styles[i] | bits : styles[i] & ~bits;
        }
    }

    /**
     * True when every character in the range has all the bits. An empty range is never styled.
     */
    public boolean hasStyle(int start, int end, int bits) {
        if (start >= end) {
            return false;
        }
        for (int i = start; i < end; i++) {
            if ((styles[i] & bits) != bits) {
                return false;
            }
        }
        return true;
    }

    public void setColor(int start, int end, int color) {
        Arrays.fill(colors, start, end, color);
    }

    public void alignRange(int start, int end, TextAlign align) {
        int first = paragraphAt(start);
        int last = paragraphAt(Math.max(start, end));
        for (int paragraph = first; paragraph <= last; paragraph++) {
            aligns.set(paragraph, align);
        }
    }

    /**
     * Maximal stretches of the same style inside {@code [start, end)}, never crossing a newline.
     */
    public List<Run> runs(int start, int end) {
        List<Run> runs = new ArrayList<>();
        int runStart = start;
        for (int i = start + 1; i <= end; i++) {
            boolean split = i == end || styles[i] != styles[runStart] || colors[i] != colors[runStart] || text.charAt(i) == '\n' || text.charAt(i - 1) == '\n';
            if (split) {
                if (start < end) {
                    runs.add(new Run(runStart, i, styles[runStart], colors[runStart]));
                }
                runStart = i;
            }
        }
        return runs;
    }
}
