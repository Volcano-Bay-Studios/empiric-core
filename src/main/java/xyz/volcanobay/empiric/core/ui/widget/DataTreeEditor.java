package xyz.volcanobay.empiric.core.ui.widget;

import xyz.volcanobay.empiric.core.data.tree.DataNode;
import xyz.volcanobay.empiric.core.ui.ContextEntry;
import xyz.volcanobay.empiric.core.ui.Widget;
import xyz.volcanobay.empiric.core.ui.bind.Property;
import xyz.volcanobay.empiric.core.ui.layout.Align;
import xyz.volcanobay.empiric.core.ui.layout.FlexLayout;
import xyz.volcanobay.empiric.core.ui.layout.Length;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Edits a tree of data, such as a module's fields or a data entry. Objects show as foldable sections, numbers, booleans
 * and text get matching fields, and lists get one row per element with a menu to add and remove them. What it shows
 * and where edits go come from a {@link Source}. The rows are rebuilt only when the tree's shape changes, so values
 * that change elsewhere show without losing focus. Put it in a {@link ScrollPanel} when the tree can be long.
 */
public class DataTreeEditor extends Widget {

    private static final int NAME_WIDTH = 90;

    private final Source source;
    private String shape = null;

    public DataTreeEditor(Source source) {
        this.source = source;
        layout(FlexLayout.column(2).align(Align.STRETCH));
    }

    /**
     * Where a {@link DataTreeEditor} reads and writes. Paths are lists of object keys and list indices as text.
     */
    public interface Source {

        /**
         * The tree to show. It is read every tick, so keep it cheap. Null shows nothing.
         */
        DataNode shown();

        /**
         * Sets the value at a path. Null takes back a value set with {@link #own}, so the inherited or default value
         * shows again.
         */
        void set(List<String> path, DataNode value);

        default boolean writable() {
            return true;
        }

        /**
         * Whether the value at the path is set in what is being edited rather than inherited or defaulted. When
         * {@link #tracksOwnership()} is true, each row gets a box that shows this and takes it back when cleared.
         */
        default boolean own(List<String> path) {
            return true;
        }

        default boolean tracksOwnership() {
            return false;
        }

        /**
         * Extra entries for the right click menu of the row or section at the path. The root's path is empty.
         */
        default List<ContextEntry> menu(List<String> path) {
            return List.of();
        }
    }

    /**
     * Rebuilds the rows on the next tick even if the shape stayed the same.
     */
    public void refresh() {
        shape = null;
    }

    @Override
    protected void tick() {
        DataNode shown = source.shown();
        String next = shown == null ? "" : shown.shape(false);
        if (!next.equals(shape)) {
            shape = next;
            rebuild(shown);
        }
    }

    private void rebuild(DataNode shown) {
        clear();
        if (shown == null) {
            return;
        }
        if (shown.isObject()) {
            for (Map.Entry<String, DataNode> entry : shown.entries().entrySet()) {
                add(entry(List.of(entry.getKey()), entry.getKey(), entry.getValue()));
            }
        } else {
            add(entry(List.of(), "value", shown));
        }
    }

    private Widget entry(List<String> path, String name, DataNode value) {
        if (value.isObject()) {
            Section section = new Section(name);
            for (Map.Entry<String, DataNode> entry : value.entries().entrySet()) {
                section.add(entry(SchemaForm.append(path, entry.getKey()), entry.getKey(), entry.getValue()));
            }
            menu(section, path, null);
            return section;
        }
        if (value.isArray()) {
            Section section = new Section(name + " [" + value.elements().size() + "]");
            List<DataNode> elements = value.elements();
            for (int i = 0; i < elements.size(); i++) {
                section.add(entry(SchemaForm.append(path, String.valueOf(i)), "[" + i + "]", elements.get(i)));
            }
            menu(section, path, value);
            return section;
        }
        return row(path, name, value);
    }

    private void menu(Widget widget, List<String> path, DataNode list) {
        List<ContextEntry> entries = new ArrayList<>(source.menu(path));
        if (list != null && source.writable()) {
            entries.add(ContextEntry.of("Add element", "Add a copy of the last element, or an empty text", () -> {
                DataNode current = DataNode.at(source.shown(), path);
                DataNode next = current == null || !current.isArray() ? DataNode.array() : current.copy();
                List<DataNode> elements = next.elements();
                next.add(elements.isEmpty() ? DataNode.of("") : elements.get(elements.size() - 1).copy());
                source.set(path, next);
            }));
        }
        if (!path.isEmpty() && DataNode.isIndex(path.get(path.size() - 1)) && source.writable()) {
            entries.add(ContextEntry.of("Remove element", () -> {
                List<String> listPath = path.subList(0, path.size() - 1);
                DataNode current = DataNode.at(source.shown(), listPath);
                if (current == null || !current.isArray()) {
                    return;
                }
                int index = Integer.parseInt(path.get(path.size() - 1));
                DataNode next = DataNode.withoutElement(current, index);
                source.set(List.copyOf(listPath), next);
            }));
        }
        for (ContextEntry entry : entries) {
            widget.contextEntry(entry);
        }
    }

    private Widget row(List<String> path, String name, DataNode value) {
        Widget row = new Widget().layout(FlexLayout.row(3).align(Align.CENTER));
        if (source.tracksOwnership()) {
            Checkbox own = new Checkbox("");
            own.bind(new Property<>() {
                @Override
                public Boolean get() {
                    return source.own(path);
                }

                @Override
                public void set(Boolean value) {
                    if (value) {
                        DataNode current = DataNode.at(source.shown(), path);
                        source.set(path, current == null ? DataNode.NULL : current.copy());
                    } else {
                        source.set(path, null);
                    }
                }

                @Override
                public boolean writable() {
                    return source.writable();
                }
            });
            own.hint(() -> source.own(path) ? "Set here. Untick to use the inherited or default value." : "Inherited or default. Edit it, or tick, to set it here.");
            row.add(own);
        }
        Label label = new Label(name).width(Length.px(NAME_WIDTH));
        if (source.tracksOwnership()) {
            label.watch(() -> source.own(path), own -> label.textColor(own ? "text" : "text_dim"));
        }
        row.add(label);
        Widget editor = editor(path, value);
        editor.width(Length.FILL);
        row.add(editor);
        menu(row, path, null);
        return row;
    }

    private Widget editor(List<String> path, DataNode value) {
        return switch (value.kind()) {
            case BOOLEAN -> new Checkbox("").bind(property(path, false, DataNode::asBoolean, DataNode::of));
            case NUMBER -> {
                Object raw = value.rawValue();
                boolean integer = raw instanceof Long || raw instanceof Integer || raw instanceof Short || raw instanceof Byte;
                NumberField field = new NumberField().integer(integer).step(integer ? 1 : 0.1);
                yield field.bind(property(path, 0.0, node -> node.asNumber().doubleValue(), number -> integer ? DataNode.of(Math.round(number)) : DataNode.of(number)));
            }
            case STRING -> new TextField().bind(property(path, "", DataNode::asString, DataNode::of));
            default -> new TextField().placeholder("null").bind(property(path, "", node -> node.isNull() ? "" : node.toString(), DataTreeEditor::guess));
        };
    }

    /**
     * Reads text typed into an empty value as a boolean, a number, or else text.
     */

    private static DataNode guess(String text) {
        String trimmed = text.trim();
        if (trimmed.isEmpty()) {
            return DataNode.NULL;
        }
        if (trimmed.equals("true") || trimmed.equals("false")) {
            return DataNode.of(Boolean.parseBoolean(trimmed));
        }
        try {
            return DataNode.of(Long.parseLong(trimmed));
        } catch (NumberFormatException ignored) {
        }
        try {
            return DataNode.of(Double.parseDouble(trimmed));
        } catch (NumberFormatException ignored) {
        }
        return DataNode.of(text);
    }

    private <T> Property<T> property(List<String> path, T empty, Function<DataNode, T> read, Function<T, DataNode> write) {
        return new Property<>() {
            @Override
            public T get() {
                DataNode current = DataNode.at(source.shown(), path);
                if (current == null || current.isNull()) {
                    return empty;
                }
                try {
                    return read.apply(current);
                } catch (RuntimeException e) {
                    return empty;
                }
            }

            @Override
            public void set(T value) {
                DataNode next;
                try {
                    next = write.apply(value);
                } catch (RuntimeException e) {
                    return;
                }
                if (next.equals(DataNode.at(source.shown(), path))) {
                    return;
                }
                source.set(path, next);
            }

            @Override
            public boolean writable() {
                return source.writable();
            }
        };
    }
}
