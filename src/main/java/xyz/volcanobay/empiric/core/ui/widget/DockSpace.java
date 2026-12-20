package xyz.volcanobay.empiric.core.ui.widget;

import xyz.volcanobay.empiric.core.ui.ContextEntry;
import xyz.volcanobay.empiric.core.ui.Keys;
import xyz.volcanobay.empiric.core.ui.UiCanvas;
import xyz.volcanobay.empiric.core.ui.UiPoint;
import xyz.volcanobay.empiric.core.ui.Widget;
import xyz.volcanobay.empiric.core.ui.layout.Layout;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * A workspace of named panels that the user can arrange. Panels sit in tabbed stacks separated by draggable bars. Dragging
 * a tab onto a stack joins it, and dragging it onto an edge splits that stack. Closed panels stay alive and keep ticking,
 * so they can be reopened with their state intact.
 *
 * <p>An arrangement can be saved and restored as text with {@link #layoutState()} and {@link #applyLayout(String)}. In
 * that text, {@code h0.700(a,b)} puts a beside b, {@code v0.400(a,b)} puts a above b, the number is the first side's share
 * of the space, and {@code one|*two} is a stack of tabs with the starred tab showing.
 */
public class DockSpace extends Widget {

    /** Where a dragged panel lands relative to a stack. */
    public enum Zone {
        CENTER, LEFT, RIGHT, TOP, BOTTOM
    }

    private static final int BAR = 4;
    private static final int HEADER = 16;
    private static final int MIN_PANE = 48;
    private static final int OUTER_EDGE = 10;
    private static final int DRAG_START = 5;
    private static final double SIDE_SHARE = 0.28;
    private static final Layout MANUAL = new Layout() {
        @Override
        public int measureWidth(Widget widget) {
            return 0;
        }

        @Override
        public int measureHeight(Widget widget) {
            return 0;
        }

        @Override
        public void arrange(Widget widget) {
        }
    };

    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private final Widget parked = new Widget();
    private final List<Divider> dividers = new ArrayList<>();
    private final List<StackView> stacks = new ArrayList<>();
    private final Map<String, TabButton> tabs = new LinkedHashMap<>();
    private Node tree;
    private Widget view;
    private Entry dragging;
    private StackNode dropStack;
    private Zone dropZone;

    public DockSpace() {
        fill();
        layout(MANUAL);
        parked.layout(MANUAL);
        parked.visible(false);
        add(parked);
    }

    private static final class Entry {

        private final String id;
        private final String title;
        private final Widget content;

        private Entry(String id, String title, Widget content) {
            this.id = id;
            this.title = title;
            this.content = content;
        }
    }

    private abstract static class Node {
    }

    private static final class SplitNode extends Node {

        private final boolean vertical;
        private double ratio;
        private Node first;
        private Node second;

        private SplitNode(boolean vertical, double ratio, Node first, Node second) {
            this.vertical = vertical;
            this.ratio = ratio;
            this.first = first;
            this.second = second;
        }
    }

    private static final class StackNode extends Node {

        private final List<Entry> panels = new ArrayList<>();
        private Entry selected;
    }

    /**
     * Adds a panel, closed until a layout places it or {@link #show} opens it.
     *
     * @param id      a unique name made of letters, digits and underscores, used in saved layouts
     * @param title   the text on its tab
     * @param content the widget it shows
     */
    public <W extends Widget> W panel(String id, String title, W content) {
        entries.put(id, new Entry(id, title, content));
        parked.add(content);
        return content;
    }

    /** Keeps a widget with no panel of its own attached and ticking, for controllers whose views live in panels. */
    public void addController(Widget controller) {
        parked.add(controller);
    }

    /** Every panel's id, in the order they were added. */
    public List<String> panelIds() {
        return List.copyOf(entries.keySet());
    }

    /** The tab text of a panel, or null if there is no such panel. */
    public String title(String id) {
        Entry entry = entries.get(id);
        return entry == null ? null : entry.title;
    }

    /** Whether a panel is placed in the workspace, even behind another tab. */
    public boolean isOpen(String id) {
        Entry entry = entries.get(id);
        return entry != null && stackOf(tree, entry) != null;
    }

    /** Whether a panel is open and its tab is the one showing. */
    public boolean isShowing(String id) {
        Entry entry = entries.get(id);
        StackNode stack = entry == null ? null : stackOf(tree, entry);
        return stack != null && stack.selected == entry;
    }

    /** Brings a panel to the front, opening it in the largest stack if it was closed. */
    public void show(String id) {
        Entry entry = entries.get(id);
        if (entry == null) {
            return;
        }
        StackNode stack = stackOf(tree, entry);
        if (stack != null) {
            select(stack, entry);
            return;
        }
        StackNode target = largestStack();
        if (target == null) {
            target = new StackNode();
            tree = target;
        }
        target.panels.add(entry);
        target.selected = entry;
        rebuild();
    }

    /** Closes a panel. Its widget keeps its state and can be shown again. */
    public void close(String id) {
        Entry entry = entries.get(id);
        if (entry != null && stackOf(tree, entry) != null) {
            take(entry);
            rebuild();
        }
    }

    /**
     * Moves a panel next to or into the stack holding another panel.
     *
     * @return false if either panel isn't available or the move would change nothing
     */
    public boolean dock(String id, String targetId, Zone zone) {
        Entry entry = entries.get(id);
        Entry target = entries.get(targetId);
        StackNode stack = target == null ? null : stackOf(tree, target);
        return entry != null && stack != null && place(entry, stack, zone);
    }

    /** The id of the panel showing at a point in root coordinates, or null. */
    public String panelAt(double rootX, double rootY) {
        for (StackView stack : stacks) {
            UiPoint local = stack.toLocal(rootX, rootY);
            if (stack.contains(local.x(), local.y())) {
                return stack.node.selected == null ? null : stack.node.selected.id;
            }
        }
        return null;
    }

    /** The bars between panes, parents before children. */
    public List<Widget> dividers() {
        return List.copyOf(dividers);
    }

    /** A panel's tab widget, or null if it is closed. */
    public Widget tab(String id) {
        return tabs.get(id);
    }

    /** The current arrangement as text. */
    public String layoutState() {
        StringBuilder out = new StringBuilder();
        write(tree, out);
        return out.toString();
    }

    /**
     * Restores an arrangement. Panels it names that don't exist are skipped, and panels it leaves out are closed.
     *
     * @return false if the text couldn't be read or places no panels, leaving the arrangement unchanged
     */
    public boolean applyLayout(String state) {
        Node parsed;
        try {
            Parser parser = new Parser(state);
            parsed = parser.node();
            if (!parser.atEnd()) {
                return false;
            }
        } catch (IllegalArgumentException e) {
            return false;
        }
        if (parsed == null) {
            return false;
        }
        tree = parsed;
        rebuild();
        return true;
    }

    private final class Parser {

        private final String text;
        private final Set<String> used = new HashSet<>();
        private int at;

        private Parser(String text) {
            this.text = text;
        }

        private boolean atEnd() {
            return at == text.length();
        }

        private Node node() {
            if (at + 1 < text.length() && (text.charAt(at) == 'h' || text.charAt(at) == 'v') && Character.isDigit(text.charAt(at + 1))) {
                return split();
            }
            return stack();
        }

        private void expect(char character) {
            if (at >= text.length() || text.charAt(at) != character) {
                throw new IllegalArgumentException("Expected " + character + " at " + at);
            }
            at++;
        }

        private Node split() {
            boolean vertical = text.charAt(at) == 'v';
            at++;
            int open = text.indexOf('(', at);
            if (open < 0) {
                throw new IllegalArgumentException("Missing bracket");
            }
            double ratio = Double.parseDouble(text.substring(at, open));
            at = open + 1;
            Node first = node();
            expect(',');
            Node second = node();
            expect(')');
            if (first == null || second == null) {
                return first == null ? second : first;
            }
            return new SplitNode(vertical, Math.max(0.05, Math.min(0.95, ratio)), first, second);
        }

        private Node stack() {
            int start = at;
            while (at < text.length() && text.charAt(at) != ',' && text.charAt(at) != ')') {
                at++;
            }
            StackNode stack = new StackNode();
            for (String part : text.substring(start, at).split("\\|")) {
                boolean starred = part.startsWith("*");
                String id = starred ? part.substring(1) : part;
                Entry entry = entries.get(id);
                if (entry != null && used.add(id)) {
                    stack.panels.add(entry);
                    if (starred) {
                        stack.selected = entry;
                    }
                }
            }
            if (stack.panels.isEmpty()) {
                return null;
            }
            if (stack.selected == null) {
                stack.selected = stack.panels.getFirst();
            }
            return stack;
        }
    }

    private static void write(Node node, StringBuilder out) {
        if (node instanceof SplitNode split) {
            out.append(split.vertical ? 'v' : 'h').append(String.format(Locale.ROOT, "%.3f", split.ratio)).append('(');
            write(split.first, out);
            out.append(',');
            write(split.second, out);
            out.append(')');
        } else if (node instanceof StackNode stack) {
            for (int i = 0; i < stack.panels.size(); i++) {
                if (i > 0) {
                    out.append('|');
                }
                if (stack.panels.get(i) == stack.selected) {
                    out.append('*');
                }
                out.append(stack.panels.get(i).id);
            }
        }
    }

    private StackNode stackOf(Node node, Entry entry) {
        if (node instanceof StackNode stack) {
            return stack.panels.contains(entry) ? stack : null;
        }
        if (node instanceof SplitNode split) {
            StackNode found = stackOf(split.first, entry);
            return found != null ? found : stackOf(split.second, entry);
        }
        return null;
    }

    private StackNode largestStack() {
        StackNode best = null;
        int bestArea = -1;
        for (StackView stack : stacks) {
            int area = stack.width() * stack.height();
            if (area > bestArea) {
                bestArea = area;
                best = stack.node;
            }
        }
        return best;
    }

    private void select(StackNode stack, Entry entry) {
        stack.selected = entry;
        for (Entry panel : stack.panels) {
            panel.content.visible(panel == entry);
        }
        requestLayout();
    }

    private void take(Entry entry) {
        StackNode stack = stackOf(tree, entry);
        if (stack == null) {
            return;
        }
        int index = stack.panels.indexOf(entry);
        stack.panels.remove(index);
        if (stack.panels.isEmpty()) {
            tree = without(tree, stack);
        } else if (stack.selected == entry) {
            stack.selected = stack.panels.get(Math.min(index, stack.panels.size() - 1));
        }
    }

    private static Node without(Node node, StackNode gone) {
        if (node == gone) {
            return null;
        }
        if (node instanceof SplitNode split) {
            split.first = without(split.first, gone);
            split.second = without(split.second, gone);
            if (split.first == null || split.second == null) {
                return split.first == null ? split.second : split.first;
            }
        }
        return node;
    }

    private static Node replaced(Node node, Node old, Node fresh) {
        if (node == old) {
            return fresh;
        }
        if (node instanceof SplitNode split) {
            split.first = replaced(split.first, old, fresh);
            split.second = replaced(split.second, old, fresh);
        }
        return node;
    }

    private static Node splitWith(Node existing, Entry entry, Zone zone) {
        StackNode added = new StackNode();
        added.panels.add(entry);
        added.selected = entry;
        boolean vertical = zone == Zone.TOP || zone == Zone.BOTTOM;
        boolean addedFirst = zone == Zone.LEFT || zone == Zone.TOP;
        return addedFirst ? new SplitNode(vertical, 0.4, added, existing) : new SplitNode(vertical, 0.6, existing, added);
    }

    private boolean place(Entry entry, StackNode target, Zone zone) {
        StackNode source = stackOf(tree, entry);
        if (source == target && (zone == Zone.CENTER || target.panels.size() == 1)) {
            return false;
        }
        take(entry);
        if (zone == Zone.CENTER) {
            target.panels.add(entry);
            target.selected = entry;
        } else {
            tree = replaced(tree, target, splitWith(target, entry, zone));
        }
        rebuild();
        return true;
    }

    private void placeOuter(Entry entry, Zone zone) {
        take(entry);
        tree = tree == null ? splitlessStack(entry) : splitWith(tree, entry, zone);
        rebuild();
    }

    private static StackNode splitlessStack(Entry entry) {
        StackNode stack = new StackNode();
        stack.panels.add(entry);
        stack.selected = entry;
        return stack;
    }

    private void rebuild() {
        Widget old = view;
        dividers.clear();
        stacks.clear();
        tabs.clear();
        view = tree == null ? null : build(tree);
        if (view != null) {
            add(view);
        }
        Set<Entry> placed = new HashSet<>();
        for (StackView stack : stacks) {
            for (Entry entry : stack.node.panels) {
                stack.add(entry.content);
                entry.content.visible(entry == stack.node.selected);
                placed.add(entry);
            }
        }
        for (Entry entry : entries.values()) {
            if (!placed.contains(entry) && entry.content.parent() != parked) {
                parked.add(entry.content);
            }
        }
        if (old != null) {
            remove(old);
        }
        requestLayout();
    }

    private Widget build(Node node) {
        if (node instanceof SplitNode split) {
            SplitView splitView = new SplitView(split);
            dividers.add(splitView.divider);
            splitView.firstView = splitView.add(build(split.first));
            splitView.secondView = splitView.add(build(split.second));
            return splitView;
        }
        StackView stack = new StackView((StackNode) node);
        stacks.add(stack);
        return stack;
    }

    private void updateDrop() {
        dropStack = null;
        dropZone = null;
        UiPoint inside = toLocal(root().pointerX(), root().pointerY());
        if (!contains(inside.x(), inside.y())) {
            return;
        }
        Zone outer = outerZone(inside.x(), inside.y());
        if (outer != null) {
            dropZone = outer;
            return;
        }
        for (StackView stack : stacks) {
            UiPoint local = stack.toLocal(root().pointerX(), root().pointerY());
            if (stack.contains(local.x(), local.y())) {
                dropStack = stack.node;
                dropZone = zoneIn(stack, local.x(), local.y());
                return;
            }
        }
    }

    private Zone outerZone(double x, double y) {
        if (x < OUTER_EDGE) {
            return Zone.LEFT;
        }
        if (x >= width() - OUTER_EDGE) {
            return Zone.RIGHT;
        }
        if (y < OUTER_EDGE) {
            return Zone.TOP;
        }
        return y >= height() - OUTER_EDGE ? Zone.BOTTOM : null;
    }

    private static Zone zoneIn(StackView stack, double x, double y) {
        if (y < HEADER) {
            return Zone.CENTER;
        }
        double left = x / Math.max(1, stack.width());
        double top = (y - HEADER) / Math.max(1, stack.height() - HEADER);
        double nearest = Math.min(Math.min(left, 1 - left), Math.min(top, 1 - top));
        if (nearest >= SIDE_SHARE) {
            return Zone.CENTER;
        }
        if (nearest == left) {
            return Zone.LEFT;
        }
        if (nearest == 1 - left) {
            return Zone.RIGHT;
        }
        return nearest == top ? Zone.TOP : Zone.BOTTOM;
    }

    private void finishDrag() {
        Entry entry = dragging;
        StackNode stack = dropStack;
        Zone zone = dropZone;
        dragging = null;
        dropStack = null;
        dropZone = null;
        if (entry == null || zone == null) {
            return;
        }
        if (stack != null) {
            place(entry, stack, zone);
        } else {
            placeOuter(entry, zone);
        }
    }

    @Override
    protected void onLayout() {
        parked.setBounds(0, 0, 0, 0);
        if (view != null) {
            view.setBounds(0, 0, width(), height());
        }
    }

    @Override
    protected void draw(UiCanvas canvas, float partialTick) {
        canvas.fill(0, 0, width(), height(), color("field"));
        if (tree == null) {
            canvas.centeredText("No panels open. Use the Panels menu to add one.", width() / 2, height() / 2, color("text_dim"), false);
        }
    }

    @Override
    protected void drawOver(UiCanvas canvas, float partialTick) {
        if (dragging == null || dropZone == null) {
            return;
        }
        int x = 0;
        int y = 0;
        int w = width();
        int h = height();
        if (dropStack != null) {
            for (StackView stack : stacks) {
                if (stack.node == dropStack) {
                    UiPoint origin = toLocal(stack.toRoot(0, 0).x(), stack.toRoot(0, 0).y());
                    x = (int) origin.x();
                    y = (int) origin.y();
                    w = stack.width();
                    h = stack.height();
                }
            }
        }
        switch (dropZone) {
            case LEFT -> w = w * 2 / 5;
            case RIGHT -> {
                x += w - w * 2 / 5;
                w = w * 2 / 5;
            }
            case TOP -> h = h * 2 / 5;
            case BOTTOM -> {
                y += h - h * 2 / 5;
                h = h * 2 / 5;
            }
            default -> {
            }
        }
        int accent = color("accent");
        canvas.fill(x, y, x + w, y + h, accent & 0x00FFFFFF | 0x55000000);
        canvas.fill(x, y, x + w, y + 1, accent);
        canvas.fill(x, y + h - 1, x + w, y + h, accent);
        canvas.fill(x, y, x + 1, y + h, accent);
        canvas.fill(x + w - 1, y, x + w, y + h, accent);
    }

    private final class SplitView extends Widget {

        private final SplitNode node;
        private final Divider divider;
        private Widget firstView;
        private Widget secondView;

        private SplitView(SplitNode node) {
            this.node = node;
            layout(MANUAL);
            divider = add(new Divider(node));
        }

        @Override
        protected void onLayout() {
            int size = node.vertical ? height() : width();
            int room = Math.max(0, size - BAR);
            int first = (int) Math.round(room * node.ratio);
            first = room >= 2 * MIN_PANE ? Math.max(MIN_PANE, Math.min(room - MIN_PANE, first)) : room / 2;
            if (node.vertical) {
                firstView.setBounds(0, 0, width(), first);
                divider.setBounds(0, first, width(), BAR);
                secondView.setBounds(0, first + BAR, width(), room - first);
            } else {
                firstView.setBounds(0, 0, first, height());
                divider.setBounds(first, 0, BAR, height());
                secondView.setBounds(first + BAR, 0, room - first, height());
            }
        }
    }

    private final class Divider extends Widget {

        private final SplitNode node;
        private double grab;

        private Divider(SplitNode node) {
            this.node = node;
            layer(1);
            hint("Drag to resize");
        }

        @Override
        protected boolean interactive() {
            return true;
        }

        @Override
        protected boolean pointerDown(double x, double y, int button) {
            grab = node.vertical ? y : x;
            return button == Keys.LEFT_BUTTON;
        }

        @Override
        protected void pointerDrag(double x, double y, double dx, double dy, int button) {
            Widget split = parent();
            UiPoint local = split.toLocal(root().pointerX(), root().pointerY());
            int room = (node.vertical ? split.height() : split.width()) - BAR;
            if (room < 2 * MIN_PANE) {
                return;
            }
            double first = (node.vertical ? local.y() : local.x()) - grab;
            node.ratio = Math.max(MIN_PANE, Math.min(room - MIN_PANE, first)) / room;
            requestLayout();
        }

        @Override
        protected void draw(UiCanvas canvas, float partialTick) {
            String key = isPressed() ? "accent" : isHovered() ? "widget_hover" : "panel_border";
            if (node.vertical) {
                canvas.fill(0, 1, width(), 3, color(key));
            } else {
                canvas.fill(1, 0, 3, height(), color(key));
            }
        }
    }

    private final class StackView extends Widget {

        private final StackNode node;
        private final Widget header = new Widget() {
            @Override
            protected void onLayout() {
                arrangeTabs();
            }
        };

        private StackView(StackNode node) {
            this.node = node;
            layout(MANUAL);
            clip(true);
            header.layout(MANUAL);
            header.clip(true);
            add(header);
            for (Entry entry : node.panels) {
                TabButton tab = header.add(new TabButton(node, entry));
                tabs.put(entry.id, tab);
            }
        }

        private void arrangeTabs() {
            List<Widget> buttons = header.children();
            if (buttons.isEmpty()) {
                return;
            }
            int natural = 0;
            for (Widget button : buttons) {
                natural += ((TabButton) button).naturalWidth() + 1;
            }
            double shrink = natural > header.width() ? header.width() / (double) natural : 1;
            int x = 0;
            for (Widget button : buttons) {
                int w = Math.max(14, (int) Math.floor(((TabButton) button).naturalWidth() * shrink));
                button.setBounds(x, 0, w, HEADER);
                x += w + 1;
            }
        }

        @Override
        protected void onLayout() {
            header.setBounds(0, 0, width(), HEADER);
            for (Entry entry : node.panels) {
                entry.content.setBounds(0, HEADER, width(), Math.max(0, height() - HEADER));
            }
        }

        @Override
        protected void draw(UiCanvas canvas, float partialTick) {
            canvas.fill(0, 0, width(), height(), color("panel"));
            canvas.fill(0, HEADER - 1, width(), HEADER, color("panel_border"));
        }
    }

    private final class TabButton extends Widget {

        private final StackNode stack;
        private final Entry entry;
        private double pressX;
        private double pressY;
        private boolean pressed;

        private TabButton(StackNode stack, Entry entry) {
            this.stack = stack;
            this.entry = entry;
            hint("Drag to move this panel. Right click to close it");
        }

        private int naturalWidth() {
            return font().width(entry.title) + 10;
        }

        @Override
        protected boolean interactive() {
            return true;
        }

        @Override
        public List<ContextEntry> contextEntries() {
            return List.of(ContextEntry.of("Close " + entry.title, () -> close(entry.id)));
        }

        @Override
        protected boolean pointerDown(double x, double y, int button) {
            if (button != Keys.LEFT_BUTTON) {
                return false;
            }
            UiPoint at = toRoot(x, y);
            pressX = at.x();
            pressY = at.y();
            pressed = true;
            select(stack, entry);
            return true;
        }

        @Override
        protected void pointerDrag(double x, double y, double dx, double dy, int button) {
            if (!pressed) {
                return;
            }
            double movedX = root().pointerX() - pressX;
            double movedY = root().pointerY() - pressY;
            if (dragging == null && movedX * movedX + movedY * movedY >= DRAG_START * DRAG_START) {
                dragging = entry;
            }
            if (dragging == entry) {
                updateDrop();
            }
        }

        @Override
        protected void pointerUp(double x, double y, int button) {
            pressed = false;
            finishDrag();
        }

        @Override
        protected void draw(UiCanvas canvas, float partialTick) {
            boolean active = stack.selected == entry;
            String fill = active ? "panel" : isHovered() ? "widget_hover" : "widget";
            Draw.box(canvas, theme(), fill, "panel_border", 0, 0, width(), height());
            if (active) {
                canvas.fill(1, 0, width() - 1, 1, color("accent"));
            }
            canvas.pushClip(2, 0, width() - 2, height());
            canvas.text(entry.title, 5, (height() - font().lineHeight()) / 2 + 1, color(active ? "text" : "text_dim"), false);
            canvas.popClip();
        }
    }
}
