package xyz.volcanobay.empiric.core.ui.widget;

import xyz.volcanobay.empiric.core.data.schema.JsonCursor;
import xyz.volcanobay.empiric.core.data.schema.Schema;
import xyz.volcanobay.empiric.core.data.schema.SchemaDocument;
import xyz.volcanobay.empiric.core.data.tree.DataNode;
import xyz.volcanobay.empiric.core.entry.DataInheritance;
import xyz.volcanobay.empiric.core.ui.ContextEntry;
import xyz.volcanobay.empiric.core.ui.Widget;
import xyz.volcanobay.empiric.core.ui.bind.Property;
import xyz.volcanobay.empiric.core.ui.layout.Align;
import xyz.volcanobay.empiric.core.ui.layout.FlexLayout;
import xyz.volcanobay.empiric.core.ui.layout.Insets;
import xyz.volcanobay.empiric.core.ui.layout.Length;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * A form for data described by a {@link Schema}. Each field gets a fitting widget: numbers with their range, switches,
 * pickers for choices and registry ids, lists and maps with add and remove, and a choice of kind for variants. Values
 * that aren't set in the edited data show dimmed, taken from the fallback (such as inherited parents) or the schema's
 * defaults, and editing one sets it. A set value has a reset button that takes it back. Problems show under the field
 * they name. Rows are rebuilt only when the data's shape changes, so typing never loses focus.
 */
public class SchemaForm extends Widget {

    private static final int NAME_WIDTH = 120;
    private static final int NUMBER_WIDTH = 90;
    private static final int CHOICE_WIDTH = 170;
    private static final int OPEN_ENTRIES = 2;
    private final Map<String, Boolean> opened = new HashMap<>();
    private final Map<String, String> lastReferences = new HashMap<>();

    private final SchemaDocument document;
    private final Source source;
    private RootBuilder rootBuilder;
    private String shape = null;
    private DataNode lastValue;
    private DataNode lastFallback;
    private DataNode effective = DataNode.object();

    public SchemaForm(SchemaDocument document, Source source) {
        this.document = document;
        this.source = source;
        layout(FlexLayout.column(2).align(Align.STRETCH));
    }

    /**
     * Where a {@link SchemaForm} reads and writes. Paths are lists of object keys and list indices as text.
     */
    public interface Source {

        /**
         * The data being edited, holding only what it sets. Read every tick, so keep it cheap.
         */
        DataNode value();

        /**
         * What unset values fall back to before the schema's defaults, such as values inherited from parents, or null.
         */
        default DataNode fallback() {
            return null;
        }

        /**
         * Sets the value at a path, or removes it when {@code value} is null.
         */
        void set(List<String> path, DataNode value);

        default boolean writable() {
            return true;
        }

        /**
         * The ids a reference may take, tags included when the reference allows them. May be empty while they load.
         */
        default List<String> options(Schema.Ref ref) {
            return List.of();
        }

        /**
         * Suggestions for a text or reference field, or null to suggest only {@link #options} for references.
         */
        default Completion.Completer completer(List<String> path, Schema schema) {
            return null;
        }

        /**
         * The user opened the list entry at the path, so a linked view, such as a 3D preview, can pick it too.
         */
        default void focused(List<String> path) {
        }

        /**
         * Problems that belong to the field at the path, shown under it.
         */
        default List<String> problems(List<String> path) {
            return List.of();
        }

        /**
         * A widget to use for the field at the path in place of the form's own, or null for the usual one. Dedicated
         * editors use it to show some fields their own way.
         */
        default Widget custom(List<String> path, Schema schema, SchemaForm form) {
            return null;
        }
    }

    /**
     * Builds the top of the form, in place of one row per field in schema order.
     */
    public interface RootBuilder {

        void build(SchemaForm form, Schema.Obj root);
    }

    /**
     * Lets a dedicated editor lay out the top level itself, such as grouping fields into sections. It is called on each
     * rebuild and can use {@link #field} and {@link #fields} for the rows.
     */
    public SchemaForm rootBuilder(RootBuilder builder) {
        this.rootBuilder = builder;
        refresh();
        return this;
    }

    public SchemaDocument document() {
        return document;
    }

    public Source source() {
        return source;
    }

    /**
     * Rebuilds the rows on the next tick even if the shape stayed the same.
     */
    public void refresh() {
        shape = null;
    }

    /**
     * The value the form shows at a path: the edited data's, else the fallback's, else the schema's default.
     */
    public DataNode effective(List<String> path) {
        DataNode found = DataNode.at(effective(), path);
        return found != null ? found : defaultAt(path);
    }

    private DataNode defaultAt(List<String> path) {
        Schema schema = document.resolve(document.root());
        DataNode found = null;
        for (int i = 0; i <= path.size(); i++) {
            while (schema instanceof Schema.Nullable || schema instanceof Schema.RefOr) {
                schema = document.resolve(schema instanceof Schema.Nullable nullable ? nullable.inner() : ((Schema.RefOr) schema).inline());
            }
            if (schema instanceof Schema.Obj object && object.defaults() != null) {
                DataNode candidate = DataNode.at(object.defaults(), path.subList(i, path.size()));
                if (candidate != null) {
                    found = candidate;
                }
            }
            if (i == path.size()) {
                break;
            }
            schema = JsonCursor.child(document, schema, path.get(i), null);
            if (schema == null) {
                break;
            }
        }
        return found;
    }

    /**
     * Whether the edited data itself sets the path.
     */
    public boolean isSet(List<String> path) {
        return DataNode.at(source.value(), path) != null;
    }

    private DataNode effective() {
        DataNode value = source.value();
        DataNode fallback = source.fallback();
        if (value != lastValue || fallback != lastFallback) {
            lastValue = value;
            lastFallback = fallback;
            DataNode merged = DataNode.object();
            if (document.resolve(document.root()) instanceof Schema.Obj object && object.defaults() != null && object.defaults().isObject()) {
                merged = object.defaults().copy();
            }
            if (fallback != null && fallback.isObject()) {
                DataInheritance.merge(merged, fallback);
            }
            if (value != null && value.isObject()) {
                DataInheritance.merge(merged, value);
            } else if (value != null) {
                merged = value;
            }
            effective = merged;
        }
        return effective;
    }

    /**
     * Sets the value at a path. Lists along the way that are only shown from the fallback or defaults are copied into
     * the edited data first, so changing one element keeps the others.
     */
    public void write(List<String> path, DataNode value) {
        for (int i = 1; i < path.size(); i++) {
            List<String> prefix = path.subList(0, i);
            DataNode shown = effective(prefix);
            if (shown != null && shown.isArray() && DataNode.at(source.value(), prefix) == null) {
                source.set(List.copyOf(prefix), shown.copy());
            }
        }
        source.set(path, value);
    }

    /**
     * Removes the keyed entry at a path. When the fallback has a value there, a null node is written instead, so the
     * inherited entry stays gone. Otherwise the entry is deleted from the edited data.
     */
    public void remove(List<String> path) {
        DataNode inherited = DataNode.at(source.fallback(), path);
        write(path, inherited != null && !inherited.isNull() ? DataNode.NULL : null);
    }

    @Override
    protected void tick() {
        DataNode shown = effective();
        String next = shown.shape(true);
        if (!next.equals(shape)) {
            shape = next;
            rebuild();
        }
    }

    private void rebuild() {
        clear();
        Schema root = document.resolve(document.root());
        if (root instanceof Schema.Obj object && rootBuilder != null) {
            rootBuilder.build(this, object);
        } else if (root instanceof Schema.Obj object) {
            fields(this, List.of(), object);
        } else {
            add(field(List.of(), "value", "", root));
        }
    }

    /**
     * Adds a row or section to {@code parent} for each field of the object at the path.
     */
    public void fields(Widget parent, List<String> path, Schema.Obj object) {
        for (Schema.Field field : object.fields()) {
            parent.add(field(append(path, field.id()), field.id(), field.doc(), field.schema()));
        }
        if (object.extra() != null) {
            DataNode shown = effective(path);
            if (shown != null && shown.isObject()) {
                for (String key : shown.entries().keySet()) {
                    if (object.field(key) == null) {
                        parent.add(field(append(path, key), key, "", object.extra()));
                    }
                }
            }
        }
    }

    /**
     * The row or section for one field, with its problems under it.
     */
    public Widget field(List<String> path, String name, String doc, Schema schema) {
        Schema resolved = document.resolve(schema);
        Widget custom = source.custom(path, resolved, this);
        Widget widget = custom != null ? custom : switch (resolved) {
            case Schema.Obj object -> objectSection(path, name, doc, object);
            case Schema.ListOf list -> listSection(path, name, doc, list);
            case Schema.MapOf map -> mapSection(path, name, doc, map);
            case Schema.Variants variants -> variantSection(path, name, doc, variants);
            case Schema.Nullable nullable -> nullableField(path, name, doc, nullable);
            case Schema.RefOr refOr -> refOrSection(path, name, doc, refOr);
            case Schema.Raw raw -> rawSection(path, name, doc);
            default -> row(path, name, doc, editor(path, resolved));
        };
        List<String> problems = source.problems(path);
        if (problems.isEmpty()) {
            return widget;
        }
        Widget wrapper = new Widget().layout(FlexLayout.column(1).align(Align.STRETCH));
        wrapper.add(widget);
        Label label = new Label(String.join("\n", problems)).textColor("error").wrap(true);
        label.padding(new Insets(NAME_WIDTH, 0, 0, 0));
        wrapper.add(label);
        return wrapper;
    }

    private Widget row(List<String> path, String name, String doc, Widget editor) {
        Widget row = new Widget().layout(FlexLayout.row(3).align(Align.CENTER));
        row.add(name(path, name, doc));
        boolean fills = size(editor);
        row.add(editor);
        if (!fills) {
            row.add(new Widget().width(Length.FILL));
        }
        row.add(reset(path));
        return row;
    }

    private static boolean size(Widget editor) {
        if (editor instanceof NumberField) {
            editor.width(Length.px(NUMBER_WIDTH));
        } else if (editor instanceof Dropdown<?>) {
            editor.width(Length.px(CHOICE_WIDTH));
        } else if (!(editor instanceof Checkbox)) {
            editor.width(Length.FILL);
            return true;
        }
        return false;
    }

    private Label name(List<String> path, String name, String doc) {
        Label label = new Label(pretty(name)).width(Length.px(NAME_WIDTH));
        label.hint(doc.isEmpty() ? name : doc + "\n(" + name + ")");
        label.watch(() -> isSet(path), set -> label.textColor(set ? "text" : "text_dim"));
        return label;
    }

    private Widget reset(List<String> path) {
        Button reset = Button.tool("icon.revert", "Reset to the inherited or default value", () -> source.set(path, null));
        reset.watch(() -> isSet(path) && source.writable(), set -> reset.visible(set));
        reset.visible(isSet(path) && source.writable());
        return reset;
    }

    /**
     * Turns {@code light_level} or {@code lightLevel} into {@code Light level}. Ids with a namespace stay as they are.
     */
    public static String pretty(String name) {
        if (name.contains(":") || name.isEmpty()) {
            return name;
        }
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c == '_' || c == '-') {
                builder.append(' ');
            } else if (Character.isUpperCase(c) && i > 0 && Character.isLowerCase(name.charAt(i - 1))) {
                builder.append(' ').append(Character.toLowerCase(c));
            } else {
                builder.append(i == 0 ? Character.toUpperCase(c) : c);
            }
        }
        return builder.toString();
    }

    private Section section(List<String> path, String title, String doc) {
        Section section = new Section(title);
        section.hint(doc.isEmpty() ? null : doc);
        if (!path.isEmpty()) {
            section.contextEntry(ContextEntry.of("Reset", "Take back what this file sets here", () -> source.set(path, null)).enabledWhen(() -> isSet(path) && source.writable()));
        }
        return section;
    }

    private Widget objectSection(List<String> path, String name, String doc, Schema.Obj object) {
        Section section = section(path, pretty(name), doc.isEmpty() ? object.doc() : doc);
        fields(section.body(), path, object);
        return section;
    }

    private Widget listSection(List<String> path, String name, String doc, Schema.ListOf list) {
        DataNode shown = effective(path);
        int size = shown != null && shown.isArray() ? shown.elements().size() : 0;
        Section section = section(path, pretty(name), doc);
        section.note(size == 0 ? "empty" : String.valueOf(size));
        Schema element = document.resolve(list.element());
        boolean simple = isSimple(element);
        for (int i = 0; i < size; i++) {
            List<String> elementPath = append(path, String.valueOf(i));
            int index = i;
            if (simple) {
                Widget row = new Widget().layout(FlexLayout.row(3).align(Align.CENTER));
                Widget editor = editor(elementPath, element);
                boolean fills = size(editor);
                row.add(editor);
                if (!fills) {
                    row.add(new Widget().width(Length.FILL));
                }
                row.add(removeButton(path, index));
                section.add(row);
            } else if (element instanceof Schema.Obj object) {
                DataNode value = shown.elements().get(i);
                Section item = new Section(entryTitle(value, i));
                item.note(summary(value, object));
                String key = String.join("/", elementPath);
                item.open(opened.getOrDefault(key, size <= OPEN_ENTRIES));
                item.watch(item::isOpen, open -> {
                    opened.put(key, open);
                    if (open) {
                        source.focused(elementPath);
                    }
                });
                if (source.writable()) {
                    item.action(Button.tool("icon.delete", "Remove", () -> removeElement(path, index)));
                }
                fields(item.body(), elementPath, object);
                item.body().padding(new Insets(8, 2, 0, 2));
                item.contextEntry(ContextEntry.of("Remove", () -> removeElement(path, index)));
                section.add(item);
            } else {
                Widget item = field(elementPath, "#" + (i + 1), "", element);
                item.contextEntry(ContextEntry.of("Remove", () -> removeElement(path, index)));
                section.add(item);
            }
        }
        if (source.writable()) {
            section.action(Button.tool("icon.add", "Add an entry", () -> {
                addElement(path, element);
                section.open(true);
            }));
        }
        return section;
    }

    private static String entryTitle(DataNode value, int index) {
        for (String key : List.of("id", "name")) {
            DataNode named = value != null && value.isObject() ? value.get(key) : null;
            if (named != null && !named.isNull() && !named.asString().isEmpty()) {
                return named.asString();
            }
        }
        return "#" + (index + 1);
    }

    private String summary(DataNode value, Schema.Obj object) {
        if (value == null || !value.isObject()) {
            return "";
        }
        StringBuilder line = new StringBuilder();
        List<String> position = new ArrayList<>();
        for (Schema.Field field : object.fields()) {
            if (field.id().equals("id") || field.id().equals("name")) {
                continue;
            }
            DataNode part = value.get(field.id());
            if (part == null || part.isNull() || part.isObject() || part.isArray()) {
                continue;
            }
            if (List.of("x", "y", "z").contains(field.id())) {
                position.add(compact(part));
            } else if (line.length() < 24 && (document.resolve(field.schema()) instanceof Schema.Choice || field.id().equals("type"))) {
                line.append(line.isEmpty() ? "" : "  ").append(part.asString());
            }
        }
        if (!position.isEmpty()) {
            line.append(line.isEmpty() ? "" : "  ").append(String.join(", ", position));
        }
        return line.toString();
    }

    private static String compact(DataNode number) {
        String text = number.toString();
        return text.endsWith(".0") ? text.substring(0, text.length() - 2) : text;
    }

    private Button removeButton(List<String> path, int index) {
        Button remove = Button.tool("icon.remove", "Remove", () -> removeElement(path, index));
        remove.visible(source.writable());
        return remove;
    }

    private void removeElement(List<String> path, int index) {
        DataNode shown = effective(path);
        if (shown == null || !shown.isArray()) {
            return;
        }
        shiftOpened(path, index);
        write(path, DataNode.withoutElement(shown, index));
    }

    private void shiftOpened(List<String> path, int removed) {
        String prefix = path.isEmpty() ? "" : String.join("/", path) + "/";
        Map<String, Boolean> shifted = new HashMap<>();
        for (Map.Entry<String, Boolean> entry : opened.entrySet()) {
            String key = entry.getKey();
            if (!key.startsWith(prefix)) {
                shifted.put(key, entry.getValue());
                continue;
            }
            String rest = key.substring(prefix.length());
            int slash = rest.indexOf('/');
            String head = slash < 0 ? rest : rest.substring(0, slash);
            int position;
            try {
                position = Integer.parseInt(head);
            } catch (NumberFormatException e) {
                shifted.put(key, entry.getValue());
                continue;
            }
            if (position == removed) {
                continue;
            }
            if (position > removed) {
                key = prefix + (position - 1) + (slash < 0 ? "" : rest.substring(slash));
            }
            shifted.put(key, entry.getValue());
        }
        opened.clear();
        opened.putAll(shifted);
    }

    private void addElement(List<String> path, Schema element) {
        DataNode shown = effective(path);
        DataNode next = shown != null && shown.isArray() ? shown.copy() : DataNode.array();
        next.add(blank(element));
        write(path, next);
    }

    private Widget mapSection(List<String> path, String name, String doc, Schema.MapOf map) {
        DataNode shown = effective(path);
        Section section = section(path, pretty(name), doc);
        section.note(shown != null && shown.isObject() && !shown.entries().isEmpty() ? String.valueOf(shown.entries().size()) : "empty");
        Schema value = document.resolve(map.value());
        if (shown != null && shown.isObject()) {
            for (String key : shown.entries().keySet()) {
                List<String> entryPath = append(path, key);
                Widget item = isSimple(value) ? row(entryPath, key, "", editor(entryPath, value)) : field(entryPath, key, "", value);
                item.contextEntry(ContextEntry.of("Remove " + key, () -> remove(entryPath)));
                section.add(item);
            }
        }
        if (source.writable()) {
            Widget add = new Widget().layout(FlexLayout.row(3).align(Align.CENTER));
            String[] key = {""};
            Widget keyEditor = keyEditor(document.resolve(map.key()), key);
            keyEditor.width(Length.FILL);
            add.add(keyEditor);
            add.add(Button.tool("icon.add", "Add this key", () -> {
                String typed = key[0].trim();
                DataNode current = effective(path);
                if (typed.isEmpty() || (current != null && current.isObject() && current.get(typed) != null)) {
                    return;
                }
                DataNode copy = current == null || !current.isObject() ? DataNode.object() : current.copy();
                copy.put(typed, blank(value));
                write(path, copy);
            }));
            section.add(add);
        }
        return section;
    }

    private Widget keyEditor(Schema key, String[] holder) {
        if (key instanceof Schema.Ref ref) {
            TextField field = new TextField().placeholder("new " + ref.registry()).bind(Property.of(() -> holder[0], value -> holder[0] = value));
            field.completer(completer(List.of(), ref)).completeOnFocus(true);
            return field;
        }
        List<String> options = key instanceof Schema.Choice choice ? choice.values() : List.of();
        if (!options.isEmpty()) {
            Dropdown<String> dropdown = new Dropdown<>(String.class, options);
            holder[0] = options.getFirst();
            dropdown.setValue(holder[0]);
            dropdown.onChange(value -> holder[0] = value);
            return dropdown;
        }
        return new TextField().placeholder("key").bind(Property.of(() -> holder[0], value -> holder[0] = value));
    }

    private Widget variantSection(List<String> path, String name, String doc, Schema.Variants variants) {
        DataNode shown = effective(path);
        String kind = shown != null && shown.isArray() && !shown.elements().isEmpty() ? shown.elements().getFirst().asString() : "";
        Section section = section(path, pretty(name), doc);
        List<String> kinds = new ArrayList<>(variants.byId().keySet());
        if (!kind.isEmpty() && !kinds.contains(kind)) {
            kinds.add(kind);
        }
        Dropdown<String> picker = new Dropdown<>(String.class, kinds);
        picker.setValue(kind.isEmpty() ? null : kind);
        picker.onChange(value -> {
            if (value == null || value.equals(kind)) {
                return;
            }
            DataNode next = DataNode.array();
            next.add(DataNode.of(value));
            Schema inner = variants.byId().get(value);
            next.add(inner == null ? DataNode.object() : blank(document.resolve(inner)));
            write(path, next);
        });
        section.add(row(path, "kind", "Which kind this is", picker));
        Schema inner = variants.byId().get(kind);
        if (inner != null) {
            Schema resolved = document.resolve(inner);
            List<String> valuePath = append(path, "1");
            if (resolved instanceof Schema.Obj object) {
                fields(section.body(), valuePath, object);
            } else {
                section.add(field(valuePath, "value", "", resolved));
            }
        }
        return section;
    }

    private Widget refOrSection(List<String> path, String name, String doc, Schema.RefOr refOr) {
        Section section = section(path, pretty(name), doc);
        refOrBody(section.body(), path, refOr);
        return section;
    }

    /**
     * Adds the File or Inline switch for the value at the path to {@code parent}, followed by the reference field or the
     * inline value's own fields. Dedicated editors use it when the field already has a title.
     */
    public void refOrBody(Widget parent, List<String> path, Schema.RefOr refOr) {
        DataNode shown = effective(path);
        boolean inline = shown != null && !shown.isNull() && shown.kind() != DataNode.Kind.STRING;
        String key = String.join("/", path);
        if (!inline && shown != null && !shown.isNull() && !shown.asString().isEmpty()) {
            lastReferences.put(key, shown.asString());
        }
        Dropdown<String> picker = new Dropdown<>(String.class, List.of("File", "Inline"));
        picker.setValue(inline ? "Inline" : "File");
        picker.onChange(value -> {
            if (value == null || value.equals(inline ? "Inline" : "File")) {
                return;
            }
            if (value.equals("Inline")) {
                write(path, blank(document.resolve(refOr.inline())));
            } else {
                write(path, DataNode.of(lastReferences.getOrDefault(key, "")));
            }
        });
        Schema resolved = document.resolve(refOr.inline());
        if (!inline) {
            Widget row = new Widget().layout(FlexLayout.row(3).align(Align.CENTER));
            size(picker);
            row.add(picker);
            Widget editor = reference(path, refOr.ref());
            editor.width(Length.FILL);
            row.add(editor);
            row.add(reset(path));
            parent.add(row);
            return;
        }
        parent.add(row(path, "source", "Point at a file or write the value here", picker));
        if (resolved instanceof Schema.Obj object) {
            fields(parent, path, object);
        } else {
            parent.add(field(path, "value", "", resolved));
        }
    }

    private Widget nullableField(List<String> path, String name, String doc, Schema.Nullable nullable) {
        DataNode shown = effective(path);
        if (shown == null || shown.isNull()) {
            Widget row = new Widget().layout(FlexLayout.row(3).align(Align.CENTER));
            row.add(name(path, name, doc));
            row.add(new Label("none").textColor("text_dim").width(Length.FILL));
            if (source.writable()) {
                row.add(new Button("Set").onPress(() -> write(path, blank(document.resolve(nullable.inner())))));
            }
            row.add(reset(path));
            return row;
        }
        Widget inner = field(path, name, doc, nullable.inner());
        inner.contextEntry(ContextEntry.of("Set to none", () -> write(path, DataNode.NULL)));
        return inner;
    }

    private Widget rawSection(List<String> path, String name, String doc) {
        Section section = section(path, pretty(name), doc.isEmpty() ? "Free-form JSON" : doc);
        section.add(new DataTreeEditor(new DataTreeEditor.Source() {
            @Override
            public DataNode shown() {
                return effective(path);
            }

            @Override
            public void set(List<String> relative, DataNode value) {
                List<String> full = new ArrayList<>(path);
                full.addAll(relative);
                write(List.copyOf(full), value);
            }

            @Override
            public boolean writable() {
                return source.writable();
            }
        }));
        return section;
    }

    private boolean isSimple(Schema schema) {
        return switch (schema) {
            case Schema.Bool bool -> true;
            case Schema.Num num -> true;
            case Schema.Text text -> true;
            case Schema.Ref ref -> true;
            case Schema.Choice choice -> true;
            case Schema.Tuple tuple -> true;
            default -> false;
        };
    }

    /**
     * The widget that edits one plain value: a number, switch, text, choice, reference or tuple.
     */
    public Widget editor(List<String> path, Schema schema) {
        return switch (schema) {
            case Schema.Bool bool -> new Checkbox("").bind(property(path, false, DataNode::asBoolean, DataNode::of));
            case Schema.Num num -> {
                NumberField field = new NumberField().integer(num.integer()).step(num.integer() ? 1 : 0.1);
                if (Double.isFinite(num.min()) && Double.isFinite(num.max())) {
                    field.range(num.min(), num.max());
                }
                yield field.bind(property(path, 0.0, node -> node.asNumber().doubleValue(),
                        number -> num.integer() ? DataNode.of(Math.round(number)) : DataNode.of(number)));
            }
            case Schema.Choice choice -> choice(path, choice.values());
            case Schema.Ref ref -> reference(path, ref);
            case Schema.Tuple tuple -> tuple(path, tuple);
            case Schema.Text text -> {
                TextField field = new TextField().placeholder(text.format());
                Completion.Completer completer = completer(path, text);
                if (completer != null) {
                    field.completer(completer);
                }
                yield field.bind(property(path, "", DataNode::asString, DataNode::of));
            }
            default -> new TextField().bind(property(path, "", node -> node.isNull() ? "" : node.toString(), DataNode::of));
        };
    }

    private Widget choice(List<String> path, List<String> values) {
        List<String> options = new ArrayList<>(values);
        DataNode shown = effective(path);
        if (shown != null && !shown.isNull() && !options.contains(shown.asString())) {
            options.add(shown.asString());
        }
        Dropdown<String> dropdown = new Dropdown<>(String.class, options);
        return dropdown.bind(property(path, options.isEmpty() ? "" : options.getFirst(), DataNode::asString, DataNode::of));
    }

    private Widget reference(List<String> path, Schema.Ref ref) {
        TextField field = new TextField().placeholder(ref.registry() + (ref.tags() ? " id or #tag" : " id"));
        field.completer(completer(path, ref)).completeOnFocus(true);
        field.hint(ref.registry() + (ref.tags() ? ", or a #tag" : ""));
        return field.bind(property(path, "", DataNode::asString, DataNode::of));
    }

    private Completion.Completer completer(List<String> path, Schema schema) {
        Completion.Completer custom = source.completer(path, schema);
        if (custom != null || !(schema instanceof Schema.Ref ref)) {
            return custom;
        }
        return Completion.of(() -> source.options(ref));
    }

    private Widget tuple(List<String> path, Schema.Tuple tuple) {
        Widget row = new Widget().layout(FlexLayout.row(2).align(Align.CENTER));
        for (int i = 0; i < tuple.parts().size(); i++) {
            Widget part = editor(append(path, String.valueOf(i)), document.resolve(tuple.parts().get(i)));
            if (part instanceof NumberField number) {
                number.compact();
            }
            part.width(Length.FILL);
            row.add(part);
        }
        return row;
    }

    /**
     * An empty value of the schema's kind, used when adding to a list or map.
     */
    public DataNode blank(Schema schema) {
        Schema resolved = document.resolve(schema);
        return switch (resolved) {
            case Schema.Bool bool -> DataNode.of(false);
            case Schema.Num num -> {
                double start = Math.min(num.max(), Math.max(num.min(), 0));
                yield num.integer() ? DataNode.of(Math.round(start)) : DataNode.of(start);
            }
            case Schema.Choice choice -> DataNode.of(choice.values().isEmpty() ? "" : choice.values().getFirst());
            case Schema.ListOf list -> DataNode.array();
            case Schema.MapOf map -> DataNode.object();
            case Schema.Obj object -> object.defaults() != null && object.defaults().isObject() ? object.defaults().copy() : DataNode.object();
            case Schema.Tuple tuple -> {
                DataNode array = DataNode.array();
                tuple.parts().forEach(part -> array.add(blank(part)));
                yield array;
            }
            case Schema.Nullable nullable -> blank(nullable.inner());
            case Schema.RefOr refOr -> DataNode.of("");
            case Schema.Variants variants -> {
                DataNode array = DataNode.array();
                String first = variants.byId().keySet().stream().findFirst().orElse("");
                array.add(DataNode.of(first));
                Schema inner = variants.byId().get(first);
                array.add(inner == null ? DataNode.object() : blank(inner));
                yield array;
            }
            case Schema.Raw raw -> DataNode.object();
            default -> DataNode.of("");
        };
    }

    private <T> Property<T> property(List<String> path, T empty, Function<DataNode, T> read, Function<T, DataNode> convert) {
        return new Property<>() {
            @Override
            public T get() {
                DataNode current = effective(path);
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
                    next = convert.apply(value);
                } catch (RuntimeException e) {
                    return;
                }
                if (next.equals(effective(path))) {
                    return;
                }
                write(path, next);
            }

            @Override
            public boolean writable() {
                return source.writable();
            }
        };
    }

    public static List<String> append(List<String> path, String key) {
        List<String> next = new ArrayList<>(path);
        next.add(key);
        return List.copyOf(next);
    }
}
