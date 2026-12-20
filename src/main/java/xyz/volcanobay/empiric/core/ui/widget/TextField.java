package xyz.volcanobay.empiric.core.ui.widget;

import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * One line of editable text with a cursor, selection, word jumps and the clipboard. It is a {@link TextArea} of one row,
 * where Enter submits instead of starting a new line. Cursor positions always sit between code points, so surrogate
 * pairs are never split.
 */
public class TextField extends TextArea {

    public TextField() {
        this("");
    }

    public TextField(String text) {
        super(text, true);
    }

    @Override
    public TextField maxLength(int maxLength) {
        super.maxLength(maxLength);
        return this;
    }

    public TextField filter(Predicate<String> filter) {
        this.filter = filter;
        return this;
    }

    public TextField placeholder(String placeholder) {
        this.placeholder = placeholder;
        return this;
    }

    /**
     * Shows a list of suggestions under the field while it is being edited. Ctrl+Space opens it on demand, Up and Down
     * move the highlight, Tab or Enter accept the highlighted suggestion and Escape closes the list.
     */
    @Override
    public TextField completer(Completion.Completer completer) {
        super.completer(completer);
        return this;
    }

    /**
     * Whether the suggestions open as soon as the field is focused, even when there is nothing typed yet. Off by default.
     */
    public TextField completeOnFocus(boolean completeOnFocus) {
        this.completeOnFocus = completeOnFocus;
        return this;
    }

    public TextField onSubmit(Consumer<String> listener) {
        submitted.add(listener);
        return this;
    }

    /**
     * Calls the listener with the new text after the user picks a suggestion.
     */
    public TextField onAccept(Consumer<String> listener) {
        accepted.add(listener);
        return this;
    }

    @Override
    protected int contentWidth() {
        return 100;
    }
}
