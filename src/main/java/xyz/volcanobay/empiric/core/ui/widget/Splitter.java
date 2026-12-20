package xyz.volcanobay.empiric.core.ui.widget;

import xyz.volcanobay.empiric.core.ui.Keys;
import xyz.volcanobay.empiric.core.ui.UiCanvas;
import xyz.volcanobay.empiric.core.ui.Widget;
import xyz.volcanobay.empiric.core.ui.layout.Length;

/**
 * A bar between two panes that drags to resize one of them. It sits in a row by default, and {@link #stacked} makes one
 * for a column.
 */
public class Splitter extends Widget {

    private static final int THICKNESS = 4;

    private final Widget pane;
    private final boolean before;
    private final boolean vertical;
    private int min = 40;
    private int max = 2000;
    private Widget other;
    private int otherMin;
    private double carry;
    private boolean dragged;

    /**
     * @param pane   the pane whose width changes
     * @param before whether that pane is left of the bar, so dragging right widens it
     */
    public Splitter(Widget pane, boolean before) {
        this(pane, before, false);
    }

    private Splitter(Widget pane, boolean before, boolean vertical) {
        this.pane = pane;
        this.before = before;
        this.vertical = vertical;
        if (vertical) {
            width(Length.FILL);
            height(Length.px(THICKNESS));
        } else {
            width(Length.px(THICKNESS));
            height(Length.FILL);
        }
        hint("Drag to resize");
    }

    /**
     * A bar between two panes in a column.
     *
     * @param pane   the pane whose height changes
     * @param before whether that pane is above the bar, so dragging down makes it taller
     */
    public static Splitter stacked(Widget pane, boolean before) {
        return new Splitter(pane, before, true);
    }

    public Splitter limits(int min, int max) {
        this.min = min;
        this.max = max;
        return this;
    }

    /**
     * Stops the bar from squeezing a neighbouring pane below a size, including when the window shrinks.
     *
     * @param other    the pane that gives up space
     * @param otherMin the smallest size it may reach
     */
    public Splitter keeping(Widget other, int otherMin) {
        this.other = other;
        this.otherMin = otherMin;
        return this;
    }

    private int size(Widget widget) {
        return vertical ? widget.height() : widget.width();
    }

    private void resize(int next) {
        if (vertical) {
            pane.height(Length.px(next));
        } else {
            pane.width(Length.px(next));
        }
    }

    @Override
    protected boolean interactive() {
        return true;
    }

    @Override
    protected boolean pointerDown(double x, double y, int button) {
        carry = 0;
        return button == Keys.LEFT_BUTTON;
    }

    @Override
    protected void pointerDrag(double x, double y, double dx, double dy, int button) {
        int current = size(pane);
        carry += before ? (vertical ? dy : dx) : -(vertical ? dy : dx);
        int step = (int) carry;
        carry -= step;
        int limit = other == null ? max : Math.min(max, current + size(other) - otherMin);
        int next = Math.max(min, Math.min(limit, current + step));
        if (next != current) {
            resize(next);
            dragged = true;
        }
    }

    @Override
    protected void tick() {
        if (dragged && other != null && size(other) < otherMin && size(pane) > min) {
            resize(Math.max(min, size(pane) - (otherMin - size(other))));
        }
    }

    @Override
    protected void draw(UiCanvas canvas, float partialTick) {
        String key = isPressed() ? "accent" : isHovered() ? "widget_hover" : "widget_border";
        int inset = isPressed() || isHovered() ? 0 : 1;
        if (vertical) {
            canvas.fill(0, THICKNESS / 2 - 1 + inset, width(), THICKNESS / 2 + 1, color(key));
        } else {
            canvas.fill(THICKNESS / 2 - 1 + inset, 0, THICKNESS / 2 + 1, height(), color(key));
        }
    }
}
