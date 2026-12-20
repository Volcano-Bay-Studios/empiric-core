package xyz.volcanobay.empiric.core.ui.text;

import xyz.volcanobay.empiric.core.ui.UiCanvas;
import xyz.volcanobay.empiric.core.ui.UiFont;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntUnaryOperator;

/**
 * Wraps a {@link StyledText} into lines for a width and maps between offsets and positions. All positions are in
 * pixels relative to the layout's top left corner. A width of zero or less means no wrapping. Headings are drawn larger
 * and bold, list items and quotes are indented, and with {@link Pages} the lines flow down fixed-size pages.
 */
public final class TextLayout {

    private static final int NEWLINE_MARK = 3;
    private static final int INDENT = 10;
    private static final int RULE_HEIGHT = 7;
    private static final int QUOTE_COLOR = 0xFF8A8A8A;

    /**
     * Fixed-size pages: lines flow down a page inside its margin and continue at the top of the next one. Line positions
     * include the page offset, so page {@code n} starts at {@code n * (height + gap)}.
     */
    public record Pages(int height, int gap, int margin) {
    }

    /**
     * One visual line. {@code start} to {@code end} is the text it owns (including spaces it wrapped on),
     * {@code last} marks the final line of a paragraph, and {@code extra} is the pixels added to every interior space
     * when the line is justified.
     */
    public record Line(int start, int end, int paragraph, int x, int y, int width, int height, float extra,
                       boolean last) {
    }

    public record Rect(int x0, int y0, int x1, int y1) {
    }

    private final StyledText text;
    private final UiFont font;
    private final int wrapWidth;
    private final Pages pages;
    private final List<Line> lines = new ArrayList<>();
    private int contentWidth;
    private int pageCount = 1;
    private int pageIndex;
    private int rowY;
    private int totalHeight;

    public TextLayout(StyledText text, UiFont font, int wrapWidth) {
        this(text, font, wrapWidth, null);
    }

    public TextLayout(StyledText text, UiFont font, int wrapWidth, Pages pages) {
        this.text = text;
        this.font = font;
        this.wrapWidth = wrapWidth <= 0 ? Integer.MAX_VALUE : wrapWidth;
        this.pages = pages;
        build();
    }

    public List<Line> lines() {
        return lines;
    }

    public int height() {
        return pages == null ? totalHeight : pageCount * (pages.height() + pages.gap()) - pages.gap();
    }

    public int pageCount() {
        return pageCount;
    }

    public int width() {
        return contentWidth;
    }

    public static float scaleOf(int kind) {
        return switch (kind) {
            case StyledText.HEADING_1 -> 1.6f;
            case StyledText.HEADING_2 -> 1.3f;
            case StyledText.HEADING_3 -> 1.1f;
            default -> 1f;
        };
    }

    private static int indentOf(int kind) {
        return kind == StyledText.BULLET || kind == StyledText.NUMBERED || kind == StyledText.QUOTE ? INDENT : 0;
    }

    private static int styleOf(int kind, int style) {
        return kind >= StyledText.HEADING_1 && kind <= StyledText.HEADING_3 ? style | StyledText.BOLD : style;
    }

    private int lineHeightOf(int kind) {
        if (kind == StyledText.RULE) {
            return RULE_HEIGHT;
        }
        return Math.round(font.lineHeight() * scaleOf(kind)) + (scaleOf(kind) > 1 ? 1 : 0);
    }

    public int measure(int start, int end, int paragraph) {
        int kind = text.kind(paragraph);
        int total = 0;
        for (StyledText.Run run : text.runs(start, end)) {
            total += font.width(text.substring(run.start(), run.end()), styleOf(kind, run.style()));
        }
        return Math.round(total * scaleOf(kind));
    }

    private void build() {
        for (int paragraph = 0; paragraph < text.paragraphCount(); paragraph++) {
            int start = text.paragraphStart(paragraph);
            int end = text.paragraphEnd(paragraph);
            if (pages != null && text.pin(paragraph) > pageIndex) {
                pageIndex = text.pin(paragraph);
                rowY = 0;
            }
            List<int[]> spans = wrap(start, end, paragraph);
            for (int i = 0; i < spans.size(); i++) {
                int[] span = spans.get(i);
                lines.add(place(paragraph, span[0], span[1], i == spans.size() - 1));
            }
        }
        if (pages == null) {
            totalHeight = rowY;
        }
    }

    private int innerWidth(int paragraph) {
        return wrapWidth == Integer.MAX_VALUE ? wrapWidth : Math.max(1, wrapWidth - indentOf(text.kind(paragraph)));
    }

    private List<int[]> wrap(int start, int end, int paragraph) {
        int width = innerWidth(paragraph);
        List<int[]> spans = new ArrayList<>();
        int lineStart = start;
        int pos = start;
        while (pos < end) {
            int wordEnd = pos;
            while (wordEnd < end && text.charAt(wordEnd) != ' ') {
                wordEnd++;
            }
            int tokenEnd = wordEnd;
            while (tokenEnd < end && text.charAt(tokenEnd) == ' ') {
                tokenEnd++;
            }
            if (measure(lineStart, wordEnd, paragraph) <= width) {
                pos = tokenEnd;
            } else if (lineStart < pos) {
                spans.add(new int[]{lineStart, pos});
                lineStart = pos;
            } else {
                int cut = pos;
                while (cut < wordEnd) {
                    int next = Character.offsetByCodePoints(text.text(), cut, 1);
                    if (cut > pos && measure(pos, next, paragraph) > width) {
                        break;
                    }
                    cut = next;
                }
                spans.add(new int[]{pos, cut});
                lineStart = cut;
                pos = cut;
            }
        }
        spans.add(new int[]{lineStart, end});
        return spans;
    }

    private Line place(int paragraph, int start, int end, boolean last) {
        int kind = text.kind(paragraph);
        int height = lineHeightOf(kind);
        int y;
        if (pages == null) {
            y = rowY;
            rowY += height;
        } else {
            int room = pages.height() - pages.margin() * 2;
            if (rowY + height > room && rowY > 0) {
                pageIndex++;
                rowY = 0;
            }
            y = pageIndex * (pages.height() + pages.gap()) + pages.margin() + rowY;
            rowY += height;
            pageCount = pageIndex + 1;
        }
        int visibleEnd = end;
        if (!last) {
            while (visibleEnd > start && text.charAt(visibleEnd - 1) == ' ') {
                visibleEnd--;
            }
        }
        int width = measure(start, visibleEnd, paragraph);
        contentWidth = Math.max(contentWidth, width + indentOf(kind));
        TextAlign align = text.align(paragraph);
        int space = wrapWidth == Integer.MAX_VALUE ? 0 : innerWidth(paragraph) - width;
        int x = indentOf(kind) + switch (align) {
            case CENTER -> Math.max(0, space / 2);
            case RIGHT -> Math.max(0, space);
            default -> 0;
        };
        float extra = 0;
        if (align == TextAlign.JUSTIFY && !last && space > 0) {
            int spaces = 0;
            for (int i = start; i < visibleEnd; i++) {
                if (text.charAt(i) == ' ') {
                    spaces++;
                }
            }
            if (spaces > 0) {
                extra = (float) space / spaces;
                width = innerWidth(paragraph);
            }
        }
        return new Line(start, end, paragraph, x, y, width, height, extra, last);
    }

    public int lineOf(int offset) {
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            if (offset >= line.start() && (offset < line.end() || line.last() && offset <= line.end())) {
                return i;
            }
        }
        return lines.size() - 1;
    }

    public int xOf(Line line, int offset) {
        int clamped = Math.max(line.start(), Math.min(offset, line.end()));
        float x = line.x() + measure(line.start(), clamped, line.paragraph());
        if (line.extra() > 0) {
            int visible = visibleEnd(line);
            for (int i = line.start(); i < clamped && i < visible; i++) {
                if (text.charAt(i) == ' ') {
                    x += line.extra();
                }
            }
        }
        return Math.round(x);
    }

    private int visibleEnd(Line line) {
        int end = line.end();
        while (end > line.start() && text.charAt(end - 1) == ' ') {
            end--;
        }
        return end;
    }

    /**
     * Where the caret at {@code offset} is drawn.
     */
    public Rect caret(int offset) {
        Line line = lines.get(lineOf(offset));
        int x = xOf(line, offset);
        return new Rect(x, line.y(), x + 1, line.y() + line.height());
    }

    /**
     * The offset nearest a point, clamped to the text.
     */
    public int hitTest(int x, int y) {
        int index = 0;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).y() <= y) {
                index = i;
            }
        }
        Line line = lines.get(index);
        int limit = line.last() ? line.end() : visibleEnd(line);
        int best = line.start();
        int bestDistance = Integer.MAX_VALUE;
        int offset = line.start();
        while (true) {
            int distance = Math.abs(xOf(line, offset) - x);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = offset;
            }
            if (offset >= limit) {
                break;
            }
            offset = Character.offsetByCodePoints(text.text(), offset, 1);
        }
        return best;
    }

    /**
     * The highlight boxes for a selection, one per line it touches. A selected newline extends its line a little.
     */
    public List<Rect> selection(int from, int to) {
        List<Rect> rects = new ArrayList<>();
        int low = Math.min(from, to);
        int high = Math.max(from, to);
        for (Line line : lines) {
            boolean crossesBreak = line.last() && high > line.end() && low <= line.end() && line.end() < text.length();
            int start = Math.max(low, line.start());
            int end = Math.min(high, line.end());
            if (start > end || start == end && !crossesBreak) {
                continue;
            }
            int x1 = xOf(line, end) + (crossesBreak ? NEWLINE_MARK : 0);
            rects.add(new Rect(xOf(line, start), line.y(), x1, line.y() + line.height()));
        }
        return rects;
    }

    /**
     * Draws the text with its list markers, quote bars and rules. {@code colorOf} turns a style color index into an ARGB
     * color, and is called with {@link StyledText#NO_COLOR} for text without one.
     */
    public void draw(UiCanvas canvas, int originX, int originY, IntUnaryOperator colorOf, boolean shadow) {
        int base = colorOf.applyAsInt(StyledText.NO_COLOR);
        int number = 0;
        for (Line line : lines) {
            int kind = text.kind(line.paragraph());
            boolean first = line.start() == text.paragraphStart(line.paragraph());
            if (first) {
                number = kind == StyledText.NUMBERED ? number + 1 : 0;
                drawMarker(canvas, line, kind, number, originX, originY, base);
            }
            if (kind == StyledText.QUOTE) {
                canvas.fill(originX + INDENT - 5, originY + line.y(), originX + INDENT - 4, originY + line.y() + line.height(), QUOTE_COLOR);
            }
            int end = visibleEnd(line);
            if (line.last()) {
                end = line.end();
            }
            float scale = scaleOf(kind);
            float x = originX + line.x();
            for (StyledText.Run run : text.runs(line.start(), end)) {
                int color = colorOf.applyAsInt(run.color());
                String piece = text.substring(run.start(), run.end());
                int style = styleOf(kind, run.style());
                if (line.extra() <= 0) {
                    canvas.text(StyledText.format(piece, style), Math.round(x), originY + line.y(), color, shadow, scale);
                    x += Math.round(font.width(piece, style) * scale);
                    continue;
                }
                x = drawJustified(canvas, piece, style, x, originY + line.y(), color, shadow, line.extra(), scale);
            }
        }
    }

    private void drawMarker(UiCanvas canvas, Line line, int kind, int number, int originX, int originY, int color) {
        int y = originY + line.y();
        if (kind == StyledText.BULLET) {
            canvas.text("•", originX + 2, y, color, false);
        } else if (kind == StyledText.NUMBERED) {
            String label = number + ".";
            canvas.text(label, originX + INDENT - 2 - font.width(label), y, color, false);
        } else if (kind == StyledText.RULE) {
            int right = wrapWidth == Integer.MAX_VALUE ? originX + Math.max(contentWidth, 40) : originX + wrapWidth;
            canvas.fill(originX, y + RULE_HEIGHT / 2, right, y + RULE_HEIGHT / 2 + 1, color);
        }
    }

    private float drawJustified(UiCanvas canvas, String piece, int style, float x, int y, int color, boolean shadow, float extra, float scale) {
        int from = 0;
        while (from <= piece.length()) {
            int space = piece.indexOf(' ', from);
            int to = space < 0 ? piece.length() : space;
            if (to > from) {
                String word = piece.substring(from, to);
                canvas.text(StyledText.format(word, style), Math.round(x), y, color, shadow, scale);
                x += font.width(word, style) * scale;
            }
            if (space < 0) {
                break;
            }
            x += font.width(" ", style) * scale + extra;
            from = space + 1;
        }
        return x;
    }
}
