package xyz.volcanobay.empiric.core.ui.graph;

import xyz.volcanobay.empiric.core.circuit.CircuitFrame;
import xyz.volcanobay.empiric.core.circuit.CircuitNode;
import xyz.volcanobay.empiric.core.ui.ContextEntry;
import xyz.volcanobay.empiric.core.ui.Keys;
import xyz.volcanobay.empiric.core.ui.UiCanvas;
import xyz.volcanobay.empiric.core.ui.UiPoint;
import xyz.volcanobay.empiric.core.ui.Widget;
import xyz.volcanobay.empiric.core.ui.layout.Length;
import xyz.volcanobay.empiric.core.ui.widget.TextField;

import java.util.ArrayList;
import java.util.List;

/**
 * One {@link CircuitFrame} of a {@link NodeGraphView}. Only its title bar and bottom right corner take the pointer, so
 * the graph under the rest of it stays editable.
 */
class FrameWidget extends Widget {

    private static final int TITLE = 12;
    private static final int CORNER = 8;
    private static final int MIN_SIZE = 16;
    private static final long DOUBLE_CLICK_MS = 400;

    private final NodeGraphView view;
    private final int id;
    private boolean moving;
    private boolean resizing;
    private float accumulatedX;
    private float accumulatedY;
    private float appliedX;
    private float appliedY;
    private float startW;
    private float startH;
    private final List<CircuitNode> carried = new ArrayList<>();
    private long lastClick;

    FrameWidget(NodeGraphView view, int id) {
        this.view = view;
        this.id = id;
        layer(-1);
        contextEntry(ContextEntry.of("Rename", this::rename));
        contextEntry(ContextEntry.of("Delete frame", () -> {
            if (view.canEdit()) {
                view.graph().frames.removeIf(frame -> frame.id == id);
                view.commit();
            }
        }));
    }

    int frameId() {
        return id;
    }

    CircuitFrame frame() {
        return view.graph().frame(id);
    }

    void place() {
        CircuitFrame frame = frame();
        if (frame != null) {
            setBounds(Math.round(frame.x), Math.round(frame.y), Math.round(frame.w), Math.round(frame.h));
        }
    }

    private void rename() {
        CircuitFrame frame = frame();
        if (frame == null || !view.canEdit() || root() == null) {
            return;
        }
        TextField field = new TextField(frame.title);
        field.width(Length.px(120));
        field.onSubmit(text -> {
            CircuitFrame current = frame();
            if (current != null) {
                current.title = text;
                view.commit();
            }
            root().closePopup(field);
        });
        UiPoint at = toRoot(0, 0);
        root().openPopup(field, at.x(), at.y());
        root().focus(field);
    }

    @Override
    public boolean contains(double x, double y) {
        return x >= 0 && y >= 0 && x < width() && y < height() && (y < TITLE || (x >= width() - CORNER && y >= height() - CORNER));
    }

    @Override
    protected boolean interactive() {
        return true;
    }

    @Override
    protected boolean pointerDown(double x, double y, int button) {
        CircuitFrame frame = frame();
        if (button != Keys.LEFT_BUTTON || frame == null || !view.canEdit()) {
            return false;
        }
        if (x >= width() - CORNER && y >= height() - CORNER) {
            resizing = true;
            startW = frame.w;
            startH = frame.h;
        } else {
            long now = System.currentTimeMillis();
            if (now - lastClick < DOUBLE_CLICK_MS) {
                lastClick = 0;
                rename();
                return true;
            }
            lastClick = now;
            moving = true;
            carried.clear();
            for (CircuitNode node : view.graph().nodes) {
                if (frame.holds(node)) {
                    carried.add(node);
                }
            }
        }
        accumulatedX = 0;
        accumulatedY = 0;
        appliedX = 0;
        appliedY = 0;
        return true;
    }

    @Override
    protected void pointerDrag(double x, double y, double dx, double dy, int button) {
        CircuitFrame frame = frame();
        if (frame == null || !(moving || resizing)) {
            return;
        }
        accumulatedX += (float) dx;
        accumulatedY += (float) dy;
        float snappedX = view.snap(accumulatedX);
        float snappedY = view.snap(accumulatedY);
        if (resizing) {
            frame.w = Math.max(MIN_SIZE, view.snap(startW + accumulatedX));
            frame.h = Math.max(MIN_SIZE, view.snap(startH + accumulatedY));
        } else {
            frame.x += snappedX - appliedX;
            frame.y += snappedY - appliedY;
            for (CircuitNode node : carried) {
                node.x += snappedX - appliedX;
                node.y += snappedY - appliedY;
            }
            appliedX = snappedX;
            appliedY = snappedY;
        }
        view.requestLayout();
    }

    @Override
    protected void pointerUp(double x, double y, int button) {
        if (moving || resizing) {
            moving = false;
            resizing = false;
            carried.clear();
            view.commit();
        }
    }

    @Override
    protected void draw(UiCanvas canvas, float partialTick) {
        CircuitFrame frame = frame();
        if (frame == null) {
            return;
        }
        int tint = color(frame.color) & 0xFFFFFF;
        canvas.fill(0, 0, width(), height(), tint | 0x28000000);
        canvas.fill(0, 0, width(), TITLE, tint | 0x80000000);
        canvas.outline(0, 0, width(), height(), tint | 0xC0000000);
        canvas.fill(width() - CORNER, height() - 2, width(), height(), tint | 0xFF000000);
        canvas.fill(width() - 2, height() - CORNER, width(), height(), tint | 0xFF000000);
        int textY = (TITLE - font().lineHeight()) / 2 + 1;
        canvas.text(font().trim(frame.title, width() - NodeWidget.PAD * 2), NodeWidget.PAD, textY, 0xFFFFFFFF, true);
    }
}
