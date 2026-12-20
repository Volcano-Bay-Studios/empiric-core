package xyz.volcanobay.empiric.core.ui.widget;

import xyz.volcanobay.empiric.core.ui.Keys;
import xyz.volcanobay.empiric.core.ui.UiCanvas;
import xyz.volcanobay.empiric.core.ui.UiFont;
import xyz.volcanobay.empiric.core.ui.UiPoint;
import xyz.volcanobay.empiric.core.ui.UiSprite;
import xyz.volcanobay.empiric.core.ui.Widget;
import xyz.volcanobay.empiric.core.ui.layout.Align;
import xyz.volcanobay.empiric.core.ui.layout.FlexLayout;
import xyz.volcanobay.empiric.core.ui.layout.Insets;
import xyz.volcanobay.empiric.core.ui.layout.Length;

import java.util.List;
import java.util.function.Supplier;

final class SuggestionPopup {

    private static final int MAX_ROWS = 10;
    private static final int MAX_WIDTH = 320;
    private static final int ICON_SIZE = 10;

    interface Replacer {

        void replace(int from, int to, String text);
    }

    private final ValueWidget<?> owner;
    private final Replacer replacer;
    private Completion.Completer completer;
    private String lastText = "";
    private int lastCursor;
    private boolean accepting;
    private Widget popup;
    private ScrollPanel list;
    private List<Completion.Suggestion> suggestions = List.of();
    private int highlight;

    SuggestionPopup(ValueWidget<?> owner, Replacer replacer) {
        this.owner = owner;
        this.replacer = replacer;
    }

    void completer(Completion.Completer completer) {
        this.completer = completer;
        if (completer == null) {
            close();
        }
    }

    boolean accepting() {
        return accepting;
    }

    boolean key(int key, int modifiers, Runnable openExplicit) {
        if (isOpen()) {
            switch (key) {
                case Keys.DOWN -> {
                    move(1);
                    return true;
                }
                case Keys.UP -> {
                    move(-1);
                    return true;
                }
                case Keys.TAB, Keys.ENTER, Keys.KEYPAD_ENTER -> {
                    acceptHighlighted();
                    return true;
                }
                case Keys.ESCAPE -> {
                    close();
                    return true;
                }
                default -> {
                }
            }
        }
        if (Keys.control(modifiers) && key == Keys.SPACE && completer != null) {
            openExplicit.run();
            return true;
        }
        return false;
    }

    boolean isOpen() {
        return popup != null && popup.root() != null;
    }

    private int rowHeight() {
        return owner.font().lineHeight() + 4;
    }

    void refresh(String text, int cursor, boolean explicit, boolean openEmpty, int minWidth, Supplier<UiPoint> below, Supplier<UiPoint> above) {
        if (completer == null || owner.root() == null || !owner.isFocused() || !owner.editable()) {
            close();
            return;
        }
        String token = text.substring(Completion.tokenStart(text, cursor), cursor);
        List<Completion.Suggestion> found = completer.complete(text, cursor);
        boolean onlyExact = found.size() == 1 && found.getFirst().insert().equals(token);
        if (found.isEmpty() || onlyExact || token.isEmpty() && !explicit && !openEmpty) {
            close();
            return;
        }
        close();
        lastText = text;
        lastCursor = cursor;
        suggestions = found;
        highlight = 0;
        open(minWidth, below.get(), above.get());
    }

    private void open(int minWidth, UiPoint below, UiPoint above) {
        UiFont font = owner.font();
        int widest = 0;
        for (Completion.Suggestion suggestion : suggestions) {
            int rowWidth = font.width(suggestion.label()) + 8;
            if (suggestion.icon() != null) {
                rowWidth += ICON_SIZE + 3;
            }
            if (suggestion.detail() != null) {
                rowWidth += font.width(suggestion.detail()) + 12;
            }
            widest = Math.max(widest, rowWidth);
        }
        int popupWidth = Math.min(MAX_WIDTH, Math.max(minWidth, widest + 2));
        list = new ScrollPanel().size(Length.FILL, Length.px(Math.min(suggestions.size(), MAX_ROWS) * rowHeight()));
        list.content().layout(FlexLayout.column(0).align(Align.STRETCH));
        for (int i = 0; i < suggestions.size(); i++) {
            list.add(new Row(i, widest));
        }
        popup = new Panel().style("panel", "widget_border").padding(Insets.of(1)).width(Length.px(popupWidth));
        popup.layout(FlexLayout.column(0).align(Align.STRETCH));
        popup.add(list);
        owner.root().openPopup(popup, below.x(), below.y());
        if (popup.y() < below.y()) {
            popup.setBounds(popup.x(), (int) Math.max(0, above.y() - popup.height()), popup.width(), popup.height());
        }
    }

    void close() {
        if (popup != null && popup.root() != null) {
            popup.root().closePopup(popup);
        }
        popup = null;
        list = null;
        suggestions = List.of();
    }

    private void move(int direction) {
        if (suggestions.isEmpty()) {
            return;
        }
        highlight = Math.max(0, Math.min(suggestions.size() - 1, highlight + direction));
        int top = highlight * rowHeight();
        float offset = list.scrollOffset();
        if (top < offset) {
            list.scrollTo(top);
        } else if (top + rowHeight() > offset + list.height()) {
            list.scrollTo(top + rowHeight() - list.height());
        }
    }

    private void acceptHighlighted() {
        accept(highlight);
    }

    private void accept(int index) {
        if (index < 0 || index >= suggestions.size()) {
            return;
        }
        Completion.Suggestion suggestion = suggestions.get(index);
        close();
        accepting = true;
        replacer.replace(Completion.tokenStart(lastText, lastCursor), lastCursor, suggestion.insert());
        accepting = false;
    }

    private final class Row extends Widget {

        private final int index;
        private final int preferredWidth;

        Row(int index, int preferredWidth) {
            this.index = index;
            this.preferredWidth = preferredWidth;
        }

        @Override
        protected boolean interactive() {
            return true;
        }

        @Override
        protected boolean keepsFocus() {
            return true;
        }

        @Override
        protected boolean pointerDown(double x, double y, int button) {
            if (button != Keys.LEFT_BUTTON) {
                return false;
            }
            accept(index);
            return true;
        }

        @Override
        protected int contentWidth() {
            return preferredWidth;
        }

        @Override
        protected int contentHeight() {
            return rowHeight();
        }

        @Override
        protected void draw(UiCanvas canvas, float partialTick) {
            Completion.Suggestion suggestion = suggestions.get(index);
            if (index == highlight) {
                canvas.fill(0, 0, width(), height(), color("selection"));
            } else if (isHovered()) {
                canvas.fill(0, 0, width(), height(), color("widget_hover"));
            }
            int textX = 4;
            if (suggestion.icon() != null) {
                UiSprite sprite = theme().sprite(suggestion.icon());
                if (sprite != null) {
                    canvas.sprite(sprite, textX, (height() - ICON_SIZE) / 2, ICON_SIZE, ICON_SIZE, 0xFFFFFFFF);
                }
                textX += ICON_SIZE + 3;
            }
            int textY = (height() - font().lineHeight()) / 2 + 1;
            canvas.text(suggestion.label(), textX, textY, color("text"), false);
            if (suggestion.detail() != null) {
                canvas.text(suggestion.detail(), width() - 4 - font().width(suggestion.detail()), textY, color("text_dim"), false);
            }
        }
    }
}
