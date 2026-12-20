package xyz.volcanobay.empiric.core.ui.widget;

import xyz.volcanobay.empiric.core.ui.ContextEntry;
import xyz.volcanobay.empiric.core.ui.Keys;
import xyz.volcanobay.empiric.core.ui.UiCanvas;
import xyz.volcanobay.empiric.core.ui.UiPoint;
import xyz.volcanobay.empiric.core.ui.Widget;
import xyz.volcanobay.empiric.core.ui.layout.Align;
import xyz.volcanobay.empiric.core.ui.layout.FlexLayout;
import xyz.volcanobay.empiric.core.ui.layout.Insets;
import xyz.volcanobay.empiric.core.ui.layout.Length;

import java.util.List;
import java.util.function.Supplier;

/**
 * A row of menu titles, like a program's File and Edit menus. Clicking a title opens its entries as a
 * {@link ContextMenu}, and while one is open, resting the pointer on another title switches to it. The entries are
 * built each time the menu opens, so they can depend on the current state.
 */
public class MenuBar extends Widget {

    private final Widget titles = new Widget().layout(FlexLayout.row(0).align(Align.STRETCH));
    private final Widget trailing = new Widget().layout(FlexLayout.row(2).align(Align.CENTER));
    private ContextMenu open;
    private Title openTitle;

    public MenuBar() {
        layout(FlexLayout.row(0).align(Align.STRETCH));
        width(Length.FILL);
        add(titles);
        add(new Widget().width(Length.FILL));
        trailing.padding(new Insets(0, 0, 3, 0));
        add(trailing);
    }

    public MenuBar menu(String title, Supplier<List<ContextEntry>> entries) {
        titles.add(new Title(title, entries));
        return this;
    }

    /**
     * Puts a widget at the right end of the bar, such as a search field.
     */
    public <W extends Widget> W trailing(W widget) {
        return trailing.add(widget);
    }

    private boolean isOpen() {
        return open != null && open.root() != null;
    }

    private void openMenu(Title title) {
        closeMenu();
        List<ContextEntry> entries = title.entries.get();
        if (entries.isEmpty() || root() == null) {
            return;
        }
        open = new ContextMenu(entries);
        openTitle = title;
        UiPoint corner = title.toRoot(0, title.height());
        root().openPopup(open, corner.x(), corner.y());
    }

    private void closeMenu() {
        if (isOpen()) {
            open.root().closePopup(open);
        }
        open = null;
        openTitle = null;
    }

    @Override
    protected void draw(UiCanvas canvas, float partialTick) {
        canvas.fill(0, 0, width(), height(), color("menu_bar"));
        canvas.fill(0, height() - 1, width(), height(), color("guide"));
    }

    private final class Title extends Widget {

        private final String text;
        private final Supplier<List<ContextEntry>> entries;

        Title(String text, Supplier<List<ContextEntry>> entries) {
            this.text = text;
            this.entries = entries;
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
            openMenu(this);
            return true;
        }

        @Override
        protected void tick() {
            if (isHovered() && isOpen() && openTitle != this) {
                openMenu(this);
            }
        }

        @Override
        protected int contentWidth() {
            return root() == null ? 0 : font().width(text) + 14;
        }

        @Override
        protected int contentHeight() {
            return root() == null ? 0 : font().lineHeight() + 7;
        }

        @Override
        protected void draw(UiCanvas canvas, float partialTick) {
            boolean active = isOpen() && openTitle == this;
            if (active || isHovered()) {
                canvas.fill(0, 0, width(), height(), color(active ? "selection" : "widget_hover"));
            }
            canvas.text(text, 7, (height() - font().lineHeight()) / 2 + 1, color("text"), false);
        }
    }
}
