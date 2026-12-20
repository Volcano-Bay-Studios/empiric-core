package xyz.volcanobay.empiric.core.ui.widget;

import xyz.volcanobay.empiric.core.ui.Keys;
import xyz.volcanobay.empiric.core.ui.UiCanvas;
import xyz.volcanobay.empiric.core.ui.Widget;
import xyz.volcanobay.empiric.core.ui.layout.Align;
import xyz.volcanobay.empiric.core.ui.layout.FlexLayout;
import xyz.volcanobay.empiric.core.ui.layout.Insets;
import xyz.volcanobay.empiric.core.ui.layout.Length;

/**
 * A titled group that folds away. Clicking the header shows or hides what was added, which goes into {@link #body()}, a
 * column by default.
 */
public class Section extends Widget {

    private final Header header;
    private final Widget top = new Top();
    private final Widget actions = new Widget().layout(FlexLayout.row(1).align(Align.CENTER));
    private final Widget body = new Widget().layout(FlexLayout.column(2).align(Align.STRETCH));
    private boolean open = true;
    private String icon;
    private String note = "";

    public Section(String title) {
        header = new Header(title);
        layout(FlexLayout.column(2).align(Align.STRETCH));
        body.padding(Insets.of(2, 0));
        top.layout(FlexLayout.row(0).align(Align.CENTER));
        header.width(Length.FILL);
        top.add(header);
        top.add(actions);
        actions.padding(new Insets(0, 0, 2, 0));
        super.add(top);
        super.add(body);
    }

    /**
     * Puts a widget, usually a small {@link Button#tool} button, at the right of the header.
     */
    public <W extends Widget> W action(W widget) {
        return actions.add(widget);
    }

    /**
     * Draws the theme sprite {@code key} before the title.
     */
    public Section icon(String key) {
        this.icon = key;
        requestLayout();
        return this;
    }

    /**
     * Dim text after the title, such as a count or where the values come from.
     */
    public Section note(String note) {
        this.note = note == null ? "" : note;
        requestLayout();
        return this;
    }

    private final class Top extends Widget {

        @Override
        protected void draw(UiCanvas canvas, float partialTick) {
            canvas.fill(0, 0, width(), height(), color(header.isHovered() ? "widget_hover" : "header"));
            canvas.fill(0, height() - 1, width(), height(), color("guide"));
        }
    }

    @Override
    public <W extends Widget> W add(W child) {
        return body.add(child);
    }

    public Widget body() {
        return body;
    }

    public boolean isOpen() {
        return open;
    }

    public Section open(boolean open) {
        this.open = open;
        body.visible(open);
        return this;
    }

    public Section title(String title) {
        header.title = title;
        requestLayout();
        return this;
    }

    private final class Header extends Widget {

        private String title;

        Header(String title) {
            this.title = title;
        }

        @Override
        public boolean focusable() {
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
            open(!open);
            sound("click");
            return true;
        }

        @Override
        protected boolean key(int key, int modifiers) {
            if (key == Keys.ENTER || key == Keys.KEYPAD_ENTER || key == Keys.SPACE) {
                open(!open);
                return true;
            }
            return false;
        }

        private int iconWidth() {
            return icon != null && theme().sprite(icon) != null ? 13 : 0;
        }

        @Override
        protected int contentWidth() {
            return root() == null ? 0 : font().width(title) + 14 + iconWidth() + (note.isEmpty() ? 0 : font().width(note) + 6);
        }

        @Override
        protected int contentHeight() {
            return root() == null ? 0 : font().lineHeight() + 7;
        }

        @Override
        protected void draw(UiCanvas canvas, float partialTick) {
            if (isFocused()) {
                canvas.outline(0, 0, width(), height(), color("focus"));
            }
            float cx = 6;
            float cy = height() / 2f;
            int arrow = color("text_dim");
            if (open) {
                canvas.quad(cx - 2.5f, cy - 1.5f, cx, cy + 1.5f, cx, cy + 1.5f, cx + 2.5f, cy - 1.5f, arrow);
            } else {
                canvas.quad(cx - 1.5f, cy - 2.5f, cx - 1.5f, cy + 2.5f, cx + 1.5f, cy, cx + 1.5f, cy, arrow);
            }
            int x = 12;
            if (iconWidth() > 0) {
                Draw.icon(canvas, theme(), icon, x, (height() - 10) / 2, 10);
                x += iconWidth();
            }
            int textY = (height() - font().lineHeight()) / 2 + 1;
            canvas.text(title, x, textY, color("text"), false);
            if (!note.isEmpty()) {
                canvas.text(note, x + font().width(title) + 6, textY, color("text_dim"), false);
            }
        }
    }
}
