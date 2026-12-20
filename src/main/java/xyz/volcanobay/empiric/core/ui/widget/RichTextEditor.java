package xyz.volcanobay.empiric.core.ui.widget;

import xyz.volcanobay.empiric.core.ui.*;
import xyz.volcanobay.empiric.core.ui.text.StyledText;
import xyz.volcanobay.empiric.core.ui.text.TextAlign;
import xyz.volcanobay.empiric.core.ui.text.TextLayout;
import xyz.volcanobay.empiric.core.ui.text.TextSelection;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.function.BiFunction;

/**
 * Wrapped, aligned, styled text you can edit, built on {@link StyledText}, {@link TextLayout} and
 * {@link TextSelection}. Ctrl+B, I, U and the toolbar methods style the selection; with nothing selected they style
 * what is typed next. Tab asks the completer for text to insert at the caret. Undo and redo are Ctrl+Z and Ctrl+Y.
 */
public class RichTextEditor extends Widget {

    /**
     * The 16 vanilla chat colors, in the order of the {@code &0} to {@code &f} codes.
     */
    public static final int[] VANILLA = {
            0xFF000000, 0xFF0000AA, 0xFF00AA00, 0xFF00AAAA, 0xFFAA0000, 0xFFAA00AA, 0xFFFFAA00, 0xFFAAAAAA,
            0xFF555555, 0xFF5555FF, 0xFF55FF55, 0xFF55FFFF, 0xFFFF5555, 0xFFFF55FF, 0xFFFFFF55, 0xFFFFFFFF
    };

    private static final int INSET = 4;
    private static final int FLIP_TICKS = 10;
    private static final float SCROLL_SPEED = 16f;
    private static final float MIN_ZOOM = 0.5f;
    private static final float MAX_ZOOM = 2.5f;
    private static final float ZOOM_STEP = 0.1f;
    private static final int TAB_SPACES = 4;
    private static final int SCROLL_LINES = 3;
    private static final int HISTORY = 200;

    private record Snapshot(StyledText text, int anchor, int caret) {
    }

    private StyledText text = new StyledText();
    private final TextSelection selection = new TextSelection();
    private final Deque<Snapshot> undo = new ArrayDeque<>();
    private final Deque<Snapshot> redo = new ArrayDeque<>();
    private TextLayout layout;
    private int layoutWidth = -1;
    private int scrollY;
    private int scrollTarget;
    private float zoom = 1f;
    private float scrollPos;
    private long lastFrame;
    private int rows = 8;
    private int maxLength = 65536;
    private int goalX = -1;
    private int pendingStyle = -1;
    private int pendingColor = StyledText.NO_COLOR;
    private boolean pendingActive;
    private static final int SHADOW_REACH = 3;
    private static final float HIGHLIGHT_SPEED = 8;
    private java.util.function.Predicate<String> interactive;
    private java.util.function.Predicate<String> changed;
    private float highlightFade;
    private boolean editable = true;
    private boolean scrollable = true;
    private java.util.function.IntConsumer picker;
    private int paperWidth;
    private TextLayout.Pages pages;
    private int sheets;
    private int flipTicks;
    private Runnable flipSwap;
    private static StyledText copied;
    private int paperColor = 0xFFF3EAD0;
    private static final long DOUBLE_CLICK_MS = 400;
    private long lastClickTime;
    private int lastClickOffset = -10;
    private int inkColor = 0xFF1E1A14;
    private Runnable listener = () -> {
    };
    private BiFunction<StyledText, Integer, String> completer = (text, caret) -> null;

    public RichTextEditor rows(int rows) {
        this.rows = Math.max(1, rows);
        requestLayout();
        return this;
    }

    public RichTextEditor maxLength(int maxLength) {
        this.maxLength = maxLength;
        return this;
    }

    /**
     * Shows the text on sheets of paper of this size in pixels, with a margin inside each, flowing down them one after
     * another with a gap between.
     */
    public RichTextEditor paper(int width, int height, int margin, int gap) {
        this.paperWidth = width;
        this.pages = new TextLayout.Pages(height, gap, margin);
        layoutWidth = -1;
        requestLayout();
        return this;
    }

    /**
     * How many sheets of paper there are: that many pages are shown, and text can't run past the last one.
     */
    public RichTextEditor sheets(int sheets) {
        this.sheets = sheets;
        requestLayout();
        return this;
    }

    /**
     * Plays a page turn: the sheet closes from both sides, {@code swap} runs when it is shut, then it opens again.
     */
    public void flip(Runnable swap) {
        if (flipTicks == 0) {
            flipTicks = FLIP_TICKS;
            flipSwap = swap;
        }
    }

    public RichTextEditor paperColors(int paper, int ink) {
        this.paperColor = paper;
        this.inkColor = ink;
        return this;
    }

    /**
     * The zero-based page the caret is on.
     */
    public int currentPage() {
        TextLayout current = textLayout();
        if (current == null || pages == null) {
            return 0;
        }
        return current.caret(selection.caret()).y0() / (pages.height() + pages.gap());
    }

    /**
     * The zero-based page in the middle of the view, which follows scrolling rather than the caret.
     */
    public int visiblePage() {
        TextLayout current = textLayout();
        if (current == null || pages == null) {
            return 0;
        }
        int middle = scrollY + logicalHeight() / 2 - topInset();
        return Math.max(0, Math.min(shownPages(current) - 1, Math.floorDiv(middle, pages.height() + pages.gap())));
    }

    public float zoom() {
        return zoom;
    }

    public void zoom(float value) {
        zoom = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, Math.round(value * 20) / 20f));
        layoutWidth = -1;
        requestLayout();
    }

    public int pageCount() {
        TextLayout current = textLayout();
        return current == null ? 1 : current.pageCount();
    }

    public RichTextEditor readOnly(boolean readOnly) {
        this.editable = !readOnly;
        return this;
    }

    public RichTextEditor onChange(Runnable listener) {
        this.listener = listener;
        return this;
    }

    /**
     * Tab inserts what this returns for the text and caret offset, or does nothing for null.
     */
    public RichTextEditor completer(BiFunction<StyledText, Integer, String> completer) {
        this.completer = completer;
        return this;
    }

    public StyledText text() {
        return text;
    }

    public TextSelection selection() {
        return selection;
    }

    public void setText(StyledText value) {
        text = value.copy();
        selection.place(pages == null ? text.length() : 0);
        if (pages != null) {
            scrollTarget = 0;
            scrollPos = 0;
        }
        undo.clear();
        redo.clear();
        dirty();
    }

    /**
     * Swaps the text for a changed copy without moving the scroll or the caret.
     */
    public void refresh(StyledText value) {
        int caret = Math.min(selection.caret(), value.length());
        text = value.copy();
        selection.place(caret);
        undo.clear();
        redo.clear();
        dirty();
    }

    public int selectionStart() {
        return selection.start();
    }

    public int selectionEnd() {
        return selection.end();
    }

    public void toggleStyle(int bits) {
        if (!editable) {
            return;
        }
        if (selection.isEmpty()) {
            int current = pendingActive ? pendingStyle : styleAtCaret();
            pendingStyle = (current & bits) == bits ? current & ~bits : current | bits;
            pendingColor = pendingActive ? pendingColor : colorAtCaret();
            pendingActive = true;
            return;
        }
        remember();
        text.setStyle(selection.start(), selection.end(), bits, !text.hasStyle(selection.start(), selection.end(), bits));
        changed();
    }

    public void setColor(int colorIndex) {
        int color = colorIndex == 0 ? StyledText.NO_COLOR : colorIndex;
        if (!editable) {
            return;
        }
        if (selection.isEmpty()) {
            pendingStyle = pendingActive ? pendingStyle : styleAtCaret();
            pendingColor = color;
            pendingActive = true;
            return;
        }
        remember();
        text.setColor(selection.start(), selection.end(), color);
        changed();
    }

    public void align(TextAlign align) {
        if (!editable) {
            return;
        }
        remember();
        text.alignRange(selection.start(), selection.end(), align);
        changed();
    }

    public TextAlign alignment() {
        return text.align(text.paragraphAt(selection.caret()));
    }

    public int kind() {
        return text.kind(text.paragraphAt(selection.caret()));
    }

    /**
     * Makes the paragraphs of the selection this kind, or plain paragraphs if the caret's paragraph already is.
     */
    public void setKind(int kind) {
        if (!editable) {
            return;
        }
        remember();
        int first = text.paragraphAt(selection.start());
        int last = text.paragraphAt(selection.end());
        int target = text.kind(text.paragraphAt(selection.caret())) == kind ? StyledText.PARAGRAPH : kind;
        for (int paragraph = first; paragraph <= last; paragraph++) {
            text.kind(paragraph, target);
        }
        changed();
    }

    public boolean isStyled(int bits) {
        if (selection.isEmpty()) {
            return ((pendingActive ? pendingStyle : styleAtCaret()) & bits) == bits;
        }
        return text.hasStyle(selection.start(), selection.end(), bits);
    }

    public void undo() {
        swap(undo, redo);
    }

    public void redo() {
        swap(redo, undo);
    }

    private void swap(Deque<Snapshot> from, Deque<Snapshot> to) {
        if (from.isEmpty()) {
            return;
        }
        to.push(new Snapshot(text.copy(), selection.anchor(), selection.caret()));
        Snapshot snapshot = from.pop();
        text = snapshot.text().copy();
        selection.set(snapshot.anchor(), snapshot.caret());
        dirty();
        listener.run();
    }

    private void remember() {
        undo.push(new Snapshot(text.copy(), selection.anchor(), selection.caret()));
        while (undo.size() > HISTORY) {
            undo.removeLast();
        }
        redo.clear();
    }

    private int styleAtCaret() {
        int caret = selection.caret();
        if (caret > 0) {
            return text.style(caret - 1);
        }
        return text.length() > 0 ? text.style(0) : 0;
    }

    private int colorAtCaret() {
        int caret = selection.caret();
        if (caret > 0) {
            return text.color(caret - 1);
        }
        return text.length() > 0 ? text.color(0) : StyledText.NO_COLOR;
    }

    private void dirty() {
        layoutWidth = -1;
        goalX = -1;
        pendingActive = false;
        requestLayout();
        reveal();
    }

    private void changed() {
        dirty();
        TextLayout current = textLayout();
        if (sheets > 0 && current != null && current.pageCount() > sheets && !undo.isEmpty()) {
            Snapshot snapshot = undo.pop();
            text = snapshot.text().copy();
            selection.set(snapshot.anchor(), snapshot.caret());
            dirty();
            return;
        }
        listener.run();
    }

    private void replace(int from, int to, String insert) {
        if (!editable) {
            return;
        }
        StringBuilder clean = new StringBuilder();
        insert.replace("\r\n", "\n").replace('\r', '\n').codePoints()
                .filter(codepoint -> codepoint == '\n' || !Character.isISOControl(codepoint))
                .forEach(clean::appendCodePoint);
        String added = clean.toString();
        int room = maxLength - (text.length() - (to - from));
        if (added.length() > room) {
            added = added.substring(0, Math.max(0, room));
        }
        if (added.isEmpty() && from == to) {
            return;
        }
        remember();
        if (pendingActive && !added.isEmpty()) {
            text.replace(from, to, added, pendingStyle, pendingColor);
        } else {
            text.type(from, to, added);
        }
        selection.place(from + added.length());
        changed();
    }

    private void replaceSelection(String insert) {
        replace(selection.start(), selection.end(), insert);
    }

    private void move(int offset, boolean extend) {
        if (extend) {
            selection.extend(offset);
        } else {
            selection.place(offset);
        }
        pendingActive = false;
        reveal();
    }

    private void vertical(int direction, boolean extend) {
        TextLayout current = textLayout();
        if (current == null) {
            return;
        }
        int index = current.lineOf(selection.caret());
        if (goalX < 0) {
            goalX = current.xOf(current.lines().get(index), selection.caret());
        }
        int goal = goalX;
        int target = index + direction;
        int offset;
        if (target < 0) {
            offset = 0;
        } else if (target >= current.lines().size()) {
            offset = text.length();
        } else {
            offset = current.hitTest(goal, current.lines().get(target).y());
        }
        move(offset, extend);
        goalX = goal;
    }

    private int previous(int offset) {
        return offset <= 0 ? 0 : text.text().offsetByCodePoints(offset, -1);
    }

    private int next(int offset) {
        return offset >= text.length() ? text.length() : text.text().offsetByCodePoints(offset, 1);
    }

    private void copy() {
        if (!selection.isEmpty()) {
            copied = text.slice(selection.start(), selection.end());
            root().host().setClipboard(copied.text());
        }
    }

    /**
     * Pastes with the formatting when the clipboard still holds what was last copied from an editor.
     */
    private void paste() {
        String clipboard = root().host().clipboard();
        if (!editable || copied == null || !copied.text().equals(clipboard.replace("\r\n", "\n")) || text.length() - (selection.end() - selection.start()) + clipboard.length() > maxLength) {
            replaceSelection(clipboard);
            return;
        }
        remember();
        int start = selection.start();
        text.paste(start, selection.end(), copied);
        selection.place(start + copied.length());
        changed();
    }

    /**
     * Types a line of text on a paragraph of its own, after the caret's paragraph if that one has text.
     */
    public void insertLine(String line) {
        if (!editable) {
            return;
        }
        int paragraph = text.paragraphAt(selection.caret());
        if (text.paragraphStart(paragraph) != text.paragraphEnd(paragraph)) {
            selection.place(text.paragraphEnd(paragraph));
            replaceSelection("\n");
        }
        replaceSelection(line);
    }

    /**
     * Inserts a horizontal rule after the caret's paragraph.
     */
    public void insertRule() {
        if (!editable) {
            return;
        }
        insertLine("");
        int paragraph = text.paragraphAt(selection.caret());
        remember();
        text.kind(paragraph, StyledText.RULE);
        selection.place(text.paragraphEnd(paragraph));
        replaceSelection("\n");
        text.kind(paragraph + 1, StyledText.PARAGRAPH);
        changed();
    }

    @Override
    public boolean focusable() {
        return true;
    }

    @Override
    public boolean capturesKeyboard() {
        return true;
    }

    @Override
    protected boolean interactive() {
        return true;
    }

    @Override
    protected boolean pointerDown(double x, double y, int button) {
        if (button != Keys.LEFT_BUTTON) {
            return false;
        }
        if (clicked != null && root() != null) {
            clicked.accept(offsetAt(root().pointerX(), root().pointerY()));
        }
        TextLayout current = textLayout();
        if (current != null) {
            int logicalY = (int) (y / zoom) - topInset() + scrollY;
            int page = pages == null ? 0 : Math.floorDiv(logicalY, pages.height() + pages.gap());
            if (editable && pages != null && page >= 0 && page < shownPages(current) && !pageHasLines(current, page)) {
                startPage(current, page);
                return true;
            }
            int hit = current.hitTest((int) (x / zoom) - originX(), logicalY);
            long now = System.currentTimeMillis();
            boolean double_ = now - lastClickTime < DOUBLE_CLICK_MS && Math.abs(hit - lastClickOffset) <= 1;
            lastClickTime = double_ ? 0 : now;
            lastClickOffset = hit;
            if (double_ && editable) {
                selection.selectWord(text, hit);
                pendingActive = false;
                return true;
            }
            move(hit, false);
            if (!editable && picker != null) {
                picker.accept(current.lines().get(current.lineOf(selection.caret())).paragraph());
            }
        }
        return true;
    }

    private java.util.function.IntConsumer clicked;

    /**
     * Called on every left click with the text offset under the pointer, or -1 when the click is on empty paper.
     */
    public RichTextEditor onClick(java.util.function.IntConsumer clicked) {
        this.clicked = clicked;
        return this;
    }

    /**
     * Sets the callback for the paragraph that was clicked while the editor is read-only.
     */
    public RichTextEditor onPick(java.util.function.IntConsumer picker) {
        this.picker = picker;
        return this;
    }

    private boolean pageHasLines(TextLayout current, int page) {
        for (TextLayout.Line line : current.lines()) {
            if (line.y() / (pages.height() + pages.gap()) == page) {
                return true;
            }
        }
        return false;
    }

    /**
     * Puts an empty paragraph pinned to the top of an empty page and starts the caret in it.
     */
    private void startPage(TextLayout current, int page) {
        remember();
        int before = text.length();
        int paragraph = text.paragraphCount();
        for (TextLayout.Line line : current.lines()) {
            if (line.y() / (pages.height() + pages.gap()) > page) {
                paragraph = line.paragraph();
                break;
            }
        }
        int offset;
        if (paragraph >= text.paragraphCount()) {
            boolean lastEmpty = text.paragraphStart(text.paragraphCount() - 1) == text.length();
            if (!lastEmpty) {
                text.replace(before, before, "\n", 0, StyledText.NO_COLOR);
            }
            paragraph = text.paragraphCount() - 1;
            offset = text.length();
        } else {
            offset = text.paragraphStart(paragraph);
            text.replace(offset, offset, "\n", 0, StyledText.NO_COLOR);
        }
        text.kind(paragraph, StyledText.PARAGRAPH);
        text.align(paragraph, TextAlign.LEFT);
        text.pin(paragraph, page);
        selection.place(offset);
        changed();
    }

    @Override
    protected void pointerDrag(double x, double y, double dx, double dy, int button) {
        TextLayout current = textLayout();
        if (current != null) {
            move(current.hitTest((int) (x / zoom) - originX(), (int) (y / zoom) - topInset() + scrollY), true);
        }
    }

    @Override
    protected boolean scroll(double x, double y, double amount) {
        if (root() != null && Keys.shift(root().modifiers())) {
            zoom(zoom + (float) Math.signum(amount) * ZOOM_STEP);
            return true;
        }
        int max = maxScrollY();
        if (max <= 0 || root() == null) {
            return false;
        }
        scrollTarget = (int) Math.max(0, Math.min(max, scrollTarget - amount * SCROLL_LINES * font().lineHeight()));
        return true;
    }

    @Override
    protected boolean key(int key, int modifiers) {
        if (flipTicks > 0) {
            return true;
        }
        boolean shift = Keys.shift(modifiers);
        boolean control = Keys.control(modifiers);
        TextLayout current = textLayout();
        switch (key) {
            case Keys.LEFT ->
                    move(control ? TextSelection.moveWord(text, selection.caret(), -1) : previous(selection.caret()), shift);
            case Keys.RIGHT ->
                    move(control ? TextSelection.moveWord(text, selection.caret(), 1) : next(selection.caret()), shift);
            case Keys.UP -> vertical(-1, shift);
            case Keys.DOWN -> vertical(1, shift);
            case Keys.HOME ->
                    move(control || current == null ? 0 : current.hitTest(-1, current.lines().get(current.lineOf(selection.caret())).y()), shift);
            case Keys.END ->
                    move(control || current == null ? text.length() : current.hitTest(Integer.MAX_VALUE / 2, current.lines().get(current.lineOf(selection.caret())).y()), shift);
            case Keys.BACKSPACE -> {
                int paragraph = text.paragraphAt(selection.caret());
                if (!selection.isEmpty()) {
                    replaceSelection("");
                } else if (selection.caret() == text.paragraphStart(paragraph) && text.kind(paragraph) != StyledText.PARAGRAPH) {
                    remember();
                    text.kind(paragraph, StyledText.PARAGRAPH);
                    changed();
                } else {
                    int caret = selection.caret();
                    replace(control ? TextSelection.moveWord(text, caret, -1) : previous(caret), caret, "");
                }
            }
            case Keys.DELETE -> {
                if (!selection.isEmpty()) {
                    replaceSelection("");
                } else {
                    int caret = selection.caret();
                    replace(caret, control ? TextSelection.moveWord(text, caret, 1) : next(caret), "");
                }
            }
            case Keys.ENTER, Keys.KEYPAD_ENTER -> enter();
            case Keys.TAB -> {
                if (!editable) {
                    return false;
                }
                String completion = completer.apply(text, selection.caret());
                replaceSelection(completion == null ? " ".repeat(TAB_SPACES) : completion);
            }
            default -> {
                if (!control) {
                    return false;
                }
                shortcut(key, shift);
                return true;
            }
        }
        return true;
    }

    private boolean shortcut(int key, boolean shift) {
        switch (key) {
            case Keys.A -> selection.selectAll(text);
            case Keys.C -> copy();
            case Keys.X -> {
                copy();
                replaceSelection("");
            }
            case Keys.V -> paste();
            case Keys.Z -> {
                if (shift) {
                    redo();
                } else {
                    undo();
                }
            }
            case Keys.Y -> redo();
            case Keys.EQUAL, Keys.KEYPAD_ADD -> zoom(zoom + ZOOM_STEP);
            case Keys.MINUS, Keys.KEYPAD_SUBTRACT -> zoom(zoom - ZOOM_STEP);
            case Keys.B -> toggleStyle(StyledText.BOLD);
            case Keys.I -> toggleStyle(StyledText.ITALIC);
            case Keys.U -> toggleStyle(StyledText.UNDERLINE);
            default -> {
                return false;
            }
        }
        return true;
    }

    @Override
    protected boolean character(int codepoint, int modifiers) {
        if (!editable || flipTicks > 0 || Keys.control(modifiers) || Character.isISOControl(codepoint)) {
            return false;
        }
        replaceSelection(Character.toString(codepoint));
        typed(codepoint);
        return true;
    }

    private void enter() {
        if (!editable) {
            return;
        }
        int paragraph = text.paragraphAt(selection.caret());
        int kind = text.kind(paragraph);
        int start = text.paragraphStart(paragraph);
        int end = text.paragraphEnd(paragraph);
        boolean empty = start == end;
        if (kind >= StyledText.BULLET && kind <= StyledText.QUOTE && empty && selection.isEmpty()) {
            remember();
            text.kind(paragraph, StyledText.PARAGRAPH);
            changed();
            return;
        }
        if (kind == StyledText.PARAGRAPH && selection.isEmpty() && text.substring(start, end).equals("---") && selection.caret() == end) {
            remember();
            text.replace(start, end, "", 0, StyledText.NO_COLOR);
            text.kind(paragraph, StyledText.RULE);
            text.replace(start, start, "\n", 0, StyledText.NO_COLOR);
            text.kind(paragraph + 1, StyledText.PARAGRAPH);
            selection.place(start + 1);
            changed();
            return;
        }
        replaceSelection("\n");
        int added = text.paragraphAt(selection.caret());
        if (added > paragraph && (kind >= StyledText.HEADING_1 && kind <= StyledText.HEADING_3 || kind == StyledText.RULE)) {
            text.kind(added, StyledText.PARAGRAPH);
            changed();
        }
    }

    /**
     * Applies the typing rules for "# ", "- ", "1. " and "> " at the start of a line, and for **bold**, *italic*, ++underline++, ~~strike~~ and &c colors.
     */
    private void typed(int codepoint) {
        int caret = selection.caret();
        int paragraph = text.paragraphAt(caret);
        int start = text.paragraphStart(paragraph);
        String before = text.substring(start, caret);
        if (codepoint == ' ' && text.kind(paragraph) == StyledText.PARAGRAPH) {
            int kind = blockMarker(before.substring(0, before.length() - 1));
            if (kind != StyledText.PARAGRAPH) {
                text.replace(start, caret, "", 0, StyledText.NO_COLOR);
                text.kind(paragraph, kind);
                selection.place(start);
                changed();
                return;
            }
        }
        if (before.length() >= 2 && before.charAt(before.length() - 2) == '&' && colorCode(before.charAt(before.length() - 1)) != -2) {
            int color = colorCode(before.charAt(before.length() - 1));
            color = color == 0 ? StyledText.NO_COLOR : color;
            text.replace(caret - 2, caret, "", 0, StyledText.NO_COLOR);
            selection.place(caret - 2);
            pendingStyle = caret - 2 > 0 ? text.style(caret - 3) : 0;
            pendingColor = color;
            pendingActive = true;
            reshape();
            return;
        }
        for (String marker : new String[]{"**", "++", "~~", "*"}) {
            if (inline(marker, start, before)) {
                return;
            }
        }
    }

    private static int blockMarker(String marker) {
        return switch (marker) {
            case "#" -> StyledText.HEADING_1;
            case "##" -> StyledText.HEADING_2;
            case "###" -> StyledText.HEADING_3;
            case "-", "*", "+" -> StyledText.BULLET;
            case ">" -> StyledText.QUOTE;
            default -> marker.matches("\\d+\\.") ? StyledText.NUMBERED : StyledText.PARAGRAPH;
        };
    }

    private static int colorCode(char code) {
        if (code == 'r') {
            return StyledText.NO_COLOR;
        }
        int value = Character.digit(code, 16);
        return value >= 0 && !Character.isUpperCase(code) ? value : -2;
    }

    private boolean inline(String marker, int paragraphStart, String before) {
        if (!before.endsWith(marker)) {
            return false;
        }
        int closeAt = paragraphStart + before.length() - marker.length();
        if (marker.equals("*") && closeAt > paragraphStart && text.charAt(closeAt - 1) == '*') {
            return false;
        }
        int openAt = before.lastIndexOf(marker, before.length() - marker.length() - 1);
        if (openAt < 0) {
            return false;
        }
        openAt += paragraphStart;
        int contentStart = openAt + marker.length();
        if (closeAt - contentStart < 1 || text.charAt(contentStart) == ' ' || text.charAt(closeAt - 1) == ' ') {
            return false;
        }
        if (marker.equals("*") && (openAt > paragraphStart && text.charAt(openAt - 1) == '*' || text.charAt(contentStart) == '*')) {
            return false;
        }
        int bit = switch (marker) {
            case "**" -> StyledText.BOLD;
            case "++" -> StyledText.UNDERLINE;
            case "~~" -> StyledText.STRIKE;
            default -> StyledText.ITALIC;
        };
        text.replace(closeAt, closeAt + marker.length(), "", 0, StyledText.NO_COLOR);
        text.replace(openAt, contentStart, "", 0, StyledText.NO_COLOR);
        int end = closeAt - marker.length();
        text.setStyle(openAt, end, bit, true);
        selection.place(end);
        pendingStyle = text.style(end - 1) & ~bit;
        pendingColor = text.color(end - 1);
        pendingActive = true;
        reshape();
        return true;
    }

    /**
     * Like changed(), but keeps a pending style that a typing rule just set.
     */
    private void reshape() {
        boolean active = pendingActive;
        dirty();
        pendingActive = active;
        listener.run();
    }

    private int wrapWidth() {
        return pages == null ? Math.max(1, width() - INSET * 2) : Math.max(1, paperWidth - pages.margin() * 2);
    }

    private int topInset() {
        return pages == null ? INSET : 0;
    }

    private int shownPages(TextLayout current) {
        return Math.max(current.pageCount(), sheets);
    }

    private int logicalWidth() {
        return Math.round(width() / zoom);
    }

    private int logicalHeight() {
        return Math.round(height() / zoom);
    }

    private int originX() {
        return pages == null ? INSET : Math.max(0, (logicalWidth() - paperWidth) / 2) + pages.margin();
    }

    private TextLayout textLayout() {
        if (root() == null) {
            return null;
        }
        if (layout == null || layoutWidth != wrapWidth()) {
            layoutWidth = wrapWidth();
            layout = new TextLayout(text, font(), layoutWidth, pages);
        }
        return layout;
    }

    /**
     * Marks the paragraphs the test accepts as things that can be interacted with: a tint that fades in, and an outline
     * where the pointer is. Null turns it off.
     */
    public RichTextEditor highlight(java.util.function.Predicate<String> interactive) {
        this.interactive = interactive;
        return this;
    }

    /**
     * Marks the paragraphs the test calls changed with a green tint and bar, for showing edits against an earlier text. Null turns it off.
     */
    public RichTextEditor diff(java.util.function.Predicate<String> changed) {
        this.changed = changed;
        return this;
    }

    /**
     * A paragraph's state shown beside it: a coloured bar in the left margin, and a small label at the end of its last line
     * when there is room.
     */
    public record Status(int color, String label) {
    }

    private java.util.function.Function<String, Status> status;

    /**
     * Gives paragraphs a status from their text, asked every frame so labels can count down. Null for none, or null turns it off.
     */
    public RichTextEditor status(java.util.function.Function<String, Status> status) {
        this.status = status;
        return this;
    }

    private void drawStatus(UiCanvas canvas, TextLayout current, int originX, int originY) {
        java.util.function.Function<String, Status> lookup = status;
        if (lookup == null) {
            return;
        }
        String all = text.text();
        UiFont font = font();
        for (int paragraph = 0; paragraph < text.paragraphCount(); paragraph++) {
            Status shown = lookup.apply(all.substring(text.paragraphStart(paragraph), text.paragraphEnd(paragraph)));
            if (shown == null) {
                continue;
            }
            int top = Integer.MAX_VALUE;
            int bottom = Integer.MIN_VALUE;
            TextLayout.Line last = null;
            for (TextLayout.Line line : current.lines()) {
                if (line.paragraph() == paragraph) {
                    top = Math.min(top, line.y());
                    bottom = Math.max(bottom, line.y() + line.height());
                    last = line;
                }
            }
            if (last == null) {
                continue;
            }
            int color = 0xFF000000 | shown.color();
            canvas.fill(originX - 6, originY + top - 1, originX - 4, originY + bottom, color);
            if (shown.label() == null || shown.label().isEmpty()) {
                continue;
            }
            int labelWidth = (font.width(shown.label()) + 1) / 2;
            int x = originX + layoutWidth - labelWidth;
            if (last.x() + last.width() + 4 <= layoutWidth - labelWidth) {
                canvas.text(shown.label(), x, originY + last.y() + last.height() - font.lineHeight() / 2 - 1, color, false, 0.5f);
            }
        }
    }

    /**
     * A range of text drawn with a tint behind it and a line under it, for pointing at parts of the text.
     */
    public record Mark(int start, int end, int color) {
    }

    private List<Mark> marks = List.of();

    public RichTextEditor marks(List<Mark> marks) {
        this.marks = List.copyOf(marks);
        return this;
    }

    /**
     * @return The text offset under a point in root coordinates, or -1 when the point isn't over a line of text
     */
    public int offsetAt(double rootX, double rootY) {
        TextLayout current = textLayout();
        if (current == null || root() == null) {
            return -1;
        }
        UiPoint origin = toRoot(0, 0);
        double localX = rootX - origin.x();
        double localY = rootY - origin.y();
        if (localX < 0 || localY < 0 || localX > width() || localY > height()) {
            return -1;
        }
        int x = (int) (localX / zoom) - originX();
        int y = (int) (localY / zoom) - topInset() + scrollY;
        for (TextLayout.Line line : current.lines()) {
            if (y >= line.y() && y < line.y() + line.height() && x >= line.x() - 1 && x <= line.x() + line.width() + 1) {
                int offset = current.hitTest(x, y);
                TextLayout.Rect at = current.caret(offset);
                return x < at.x0() && offset > line.start() ? offset - 1 : offset;
            }
        }
        return -1;
    }

    private void drawMarks(UiCanvas canvas, TextLayout current, int originX, int originY) {
        for (Mark mark : marks) {
            for (TextLayout.Rect rect : current.selection(Math.max(0, mark.start()), Math.min(text.length(), mark.end()))) {
                canvas.fill(originX + rect.x0(), originY + rect.y0() - 1, originX + rect.x1(), originY + rect.y1() - 1, 0x40000000 | mark.color() & 0xFFFFFF);
                canvas.fill(originX + rect.x0(), originY + rect.y1() - 1, originX + rect.x1(), originY + rect.y1(), 0xFF000000 | mark.color());
            }
        }
    }

    private void drawChanges(UiCanvas canvas, TextLayout current, int originX, int originY) {
        java.util.function.Predicate<String> test = changed;
        if (test == null) {
            return;
        }
        String all = text.text();
        for (int paragraph = 0; paragraph < text.paragraphCount(); paragraph++) {
            if (!test.test(all.substring(text.paragraphStart(paragraph), text.paragraphEnd(paragraph)))) {
                continue;
            }
            int top = Integer.MAX_VALUE;
            int bottom = Integer.MIN_VALUE;
            for (TextLayout.Line line : current.lines()) {
                if (line.paragraph() == paragraph) {
                    top = Math.min(top, line.y());
                    bottom = Math.max(bottom, line.y() + line.height());
                }
            }
            if (top == Integer.MAX_VALUE) {
                continue;
            }
            int x0 = originX - 3;
            int x1 = originX + layoutWidth + 3;
            canvas.fill(x0, originY + top - 1, x1, originY + bottom, 0x3030A030);
            canvas.fill(x0, originY + top - 1, x0 + 2, originY + bottom, 0xFF30A030);
        }
    }

    private void drawHighlights(UiCanvas canvas, TextLayout current, int originX, int originY, float seconds) {
        float target = interactive == null ? 0 : 1;
        highlightFade += (target - highlightFade) * (1 - (float) Math.exp(-seconds * HIGHLIGHT_SPEED));
        if (Math.abs(target - highlightFade) < 0.01f) {
            highlightFade = target;
        }
        java.util.function.Predicate<String> test = interactive;
        if (test == null || highlightFade <= 0 || root() == null) {
            return;
        }
        UiPoint origin = toRoot(0, 0);
        double pointerX = (root().pointerX() - origin.x()) / zoom - originX;
        double pointerY = (root().pointerY() - origin.y()) / zoom - originY;
        String all = text.text();
        int left = -3;
        int right = layoutWidth + 3;
        for (int paragraph = 0; paragraph < text.paragraphCount(); paragraph++) {
            if (!test.test(all.substring(text.paragraphStart(paragraph), text.paragraphEnd(paragraph)))) {
                continue;
            }
            int top = Integer.MAX_VALUE;
            int bottom = Integer.MIN_VALUE;
            for (TextLayout.Line line : current.lines()) {
                if (line.paragraph() == paragraph) {
                    top = Math.min(top, line.y());
                    bottom = Math.max(bottom, line.y() + line.height());
                }
            }
            if (top == Integer.MAX_VALUE) {
                continue;
            }
            boolean hovered = isHovered() && pointerX >= left && pointerX <= right && pointerY >= top && pointerY <= bottom;
            int alpha = Math.round((hovered ? 0x55 : 0x28) * highlightFade);
            int x0 = originX + left;
            int x1 = originX + right;
            int y0 = originY + top - 1;
            int y1 = originY + bottom;
            canvas.fill(x0, y0, x1, y1, alpha << 24 | 0xB03030);
            if (hovered) {
                int line = Math.round(0xDD * highlightFade) << 24 | 0x8B1A1A;
                canvas.fill(x0, y0, x1, y0 + 1, line);
                canvas.fill(x0, y1 - 1, x1, y1, line);
                canvas.fill(x0, y0, x0 + 1, y1, line);
                canvas.fill(x1 - 1, y0, x1, y1, line);
            }
        }
    }

    /**
     * Sets whether the page scrolls. A fixed page, like a book's, never scrolls.
     */
    public RichTextEditor scrollable(boolean scrollable) {
        this.scrollable = scrollable;
        return this;
    }

    private int maxScrollY() {
        TextLayout current = textLayout();
        if (current == null || !scrollable) {
            return 0;
        }
        int content = pages == null ? current.height() : shownPages(current) * (pages.height() + pages.gap()) - pages.gap();
        return Math.max(0, content + topInset() * 2 - logicalHeight());
    }

    private void reveal() {
        TextLayout current = textLayout();
        if (current == null) {
            return;
        }
        TextLayout.Rect caret = current.caret(selection.caret());
        int top = caret.y0() + topInset();
        int bottom = caret.y1() + topInset();
        if (top < scrollTarget) {
            scrollTarget = top;
        } else if (bottom > scrollTarget + logicalHeight()) {
            scrollTarget = bottom - logicalHeight();
        }
        scrollTarget = Math.max(0, Math.min(scrollTarget, maxScrollY()));
    }

    @Override
    protected void tick() {
        if (flipTicks > 0) {
            flipTicks--;
            if (flipTicks == FLIP_TICKS / 2 && flipSwap != null) {
                flipSwap.run();
                flipSwap = null;
            }
        }
    }

    @Override
    protected void onLayout() {
        layoutWidth = -1;
    }

    @Override
    protected int contentWidth() {
        return pages == null ? 120 : paperWidth;
    }

    @Override
    protected int contentHeight() {
        return root() == null ? rows * 9 + INSET * 2 : rows * font().lineHeight() + INSET * 2;
    }

    @Override
    protected void draw(UiCanvas canvas, float partialTick) {
        TextLayout current = textLayout();
        int width = width();
        int height = height();
        if (pages == null) {
            Draw.box(canvas, theme(), "field", isFocused() ? "focus" : "widget_border", 0, 0, width, height);
        }
        if (current == null) {
            return;
        }
        if (pages == null) {
            canvas.pushClip(1, 1, width - 2, height - 2);
        } else {
            canvas.pushClip(0, 0, width + Math.round(SHADOW_REACH * zoom), height + Math.round(SHADOW_REACH * zoom));
        }
        long now = System.nanoTime();
        float seconds = lastFrame == 0 ? 1 : Math.min(0.1f, (now - lastFrame) / 1_000_000_000f);
        lastFrame = now;
        scrollTarget = Math.max(0, Math.min(scrollTarget, maxScrollY()));
        scrollPos += (scrollTarget - scrollPos) * (1 - (float) Math.exp(-seconds * SCROLL_SPEED));
        if (Math.abs(scrollTarget - scrollPos) < 0.5f) {
            scrollPos = scrollTarget;
        }
        scrollY = Math.round(scrollPos);
        canvas.push();
        canvas.scale(zoom, zoom);
        int originY = topInset() - scrollY;
        int originX = originX();
        if (pages != null) {
            int left = originX - pages.margin();
            for (int page = 0; page < shownPages(current); page++) {
                int top = originY + page * (pages.height() + pages.gap());
                canvas.fill(left + 2, top + 2, left + paperWidth + 2, top + pages.height() + 2, 0x66000000);
                canvas.fill(left, top, left + paperWidth, top + pages.height(), paperColor);
            }
        }
        drawChanges(canvas, current, originX, originY);
        drawStatus(canvas, current, originX, originY);
        drawHighlights(canvas, current, originX, originY, seconds);
        drawMarks(canvas, current, originX, originY);
        for (TextLayout.Rect rect : current.selection(selection.anchor(), selection.caret())) {
            canvas.fill(originX + rect.x0(), originY + rect.y0() - 1, originX + rect.x1(), originY + rect.y1() - 1, 0x663060C0);
        }
        int base = pages == null ? color(editable ? "text" : "text_dim") : inkColor;
        current.draw(canvas, originX, originY, index -> index == StyledText.NO_COLOR ? base : VANILLA[index & 15], false);
        if (isFocused() && editable && root().ticks() / 6 % 2 == 0) {
            TextLayout.Line line = current.lines().get(current.lineOf(selection.caret()));
            TextLayout.Rect caret = current.caret(selection.caret());
            float scale = Math.max(1f, line.height() / (float) font().lineHeight());
            canvas.text("|", originX + caret.x0() - 1, originY + caret.y0(), pages == null ? color("cursor") : inkColor, false, scale);
        }
        canvas.pop();
        if (flipTicks > 0) {
            float progress = Math.max(0f, Math.min(1f, (FLIP_TICKS - flipTicks + partialTick) / FLIP_TICKS));
            int alpha = Math.round((float) Math.sin(progress * Math.PI) * 255);
            canvas.fill(1, 1, width - 1, height - 1, alpha << 24 | paperColor & 0xFFFFFF);
        }
        canvas.popClip();
        int max = maxScrollY();
        if (max > 0) {
            int thumb = Math.max(6, height * height / (height + max));
            int top = Math.round((float) scrollY / max * (height - thumb));
            canvas.fill(width - 3, top, width - 1, top + thumb, color("scrollbar"));
        }
    }
}
