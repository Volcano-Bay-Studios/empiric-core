package xyz.volcanobay.empiric.core.ui.widget;

import xyz.volcanobay.empiric.core.ui.Keys;
import xyz.volcanobay.empiric.core.ui.UiCanvas;
import xyz.volcanobay.empiric.core.ui.Widget;

import java.util.ArrayList;
import java.util.List;

public class Button extends Widget {

    private static final int ICON = 10;

    private String text;
    private String icon;
    private boolean flat;
    private final List<Runnable> actions = new ArrayList<>();

    public Button(String text) {
        this.text = text;
    }

    public Button(String text, Runnable action) {
        this(text);
        actions.add(action);
    }

    public Button onPress(Runnable action) {
        actions.add(action);
        return this;
    }

    public Button text(String text) {
        this.text = text;
        requestLayout();
        return this;
    }

    public String text() {
        return text;
    }

    /**
     * Draws the theme sprite {@code key} before the text. A button with an icon and no text is a small square.
     */
    public Button icon(String key) {
        this.icon = key;
        requestLayout();
        return this;
    }

    /**
     * Draws only the text and icon until hovered, as toolbar and header buttons do.
     */
    public Button flat(boolean flat) {
        this.flat = flat;
        return this;
    }

    /**
     * An icon-only button with a hint, for toolbars.
     */
    public static Button tool(String icon, String hint, Runnable action) {
        Button button = new Button("", action).icon(icon).flat(true);
        button.hint(hint);
        return button;
    }

    public void press() {
        sound("click");
        for (Runnable action : actions) {
            action.run();
        }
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
        return button == Keys.LEFT_BUTTON;
    }

    @Override
    protected void pointerUp(double x, double y, int button) {
        if (contains(x, y) && isEnabled()) {
            press();
        }
    }

    @Override
    protected boolean key(int key, int modifiers) {
        if (key == Keys.ENTER || key == Keys.KEYPAD_ENTER || key == Keys.SPACE) {
            press();
            return true;
        }
        return false;
    }

    private boolean hasIcon() {
        return icon != null && root() != null && theme().sprite(icon) != null;
    }

    @Override
    protected int contentWidth() {
        if (root() == null) {
            return 0;
        }
        if (text.isEmpty() && hasIcon()) {
            return ICON + 6;
        }
        return font().width(text) + 12 + (hasIcon() ? ICON + 3 : 0);
    }

    @Override
    protected int contentHeight() {
        if (root() == null) {
            return 0;
        }
        return text.isEmpty() && hasIcon() ? ICON + 6 : font().lineHeight() + 8;
    }

    @Override
    protected void draw(UiCanvas canvas, float partialTick) {
        boolean hot = isHovered() && isEnabled();
        if (!flat || hot || isPressed() || isFocused()) {
            String fill = isPressed() ? "accent" : hot ? "widget_hover" : "widget";
            Draw.box(canvas, theme(), fill, isFocused() ? "focus" : flat ? null : "widget_border", 0, 0, width(), height());
        }
        int textWidth = font().width(text);
        boolean drawIcon = hasIcon();
        int total = textWidth + (drawIcon ? ICON + (text.isEmpty() ? 0 : 3) : 0);
        int x = (width() - total) / 2;
        if (drawIcon) {
            Draw.icon(canvas, theme(), icon, x, (height() - ICON) / 2, ICON);
            if (!isEnabled()) {
                canvas.fill(x, (height() - ICON) / 2, x + ICON, (height() - ICON) / 2 + ICON, 0x99101214);
            }
            x += ICON + 3;
        }
        if (!text.isEmpty()) {
            canvas.text(text, x, (height() - font().lineHeight()) / 2 + 1, color(isEnabled() ? "text" : "text_dim"), false);
        }
    }
}
