package xyz.volcanobay.empiric.core.ui;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.data.schema.Schema;
import xyz.volcanobay.empiric.core.data.schema.SchemaDocument;
import xyz.volcanobay.empiric.core.data.tree.DataNode;
import xyz.volcanobay.empiric.core.ui.widget.Label;
import xyz.volcanobay.empiric.core.ui.widget.NumberField;
import xyz.volcanobay.empiric.core.ui.widget.SchemaForm;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SchemaFormTest {

    private static final class Source implements SchemaForm.Source {

        DataNode value = DataNode.object();
        DataNode fallback = DataNode.object();

        @Override
        public DataNode value() {
            return value;
        }

        @Override
        public DataNode fallback() {
            return fallback;
        }

        @Override
        public void set(List<String> path, DataNode next) {
            value = DataNode.with(value, path, next);
        }

        @Override
        public List<String> problems(List<String> path) {
            return path.equals(List.of("rate")) ? List.of("too fast") : List.of();
        }
    }

    private static SchemaDocument document() {
        DataNode moduleDefaults = DataNode.object();
        moduleDefaults.put("speed", DataNode.of(7L));
        Schema.Obj module = new Schema.Obj("Module", "", List.of(new Schema.Field("speed", Schema.INT)), null, moduleDefaults);
        Schema.Obj modules = new Schema.Obj("Modules", List.of(new Schema.Field("m", new Schema.Nullable(module))));
        DataNode defaults = DataNode.object();
        defaults.put("rate", DataNode.of(2.5));
        defaults.put("mode", DataNode.of("a"));
        defaults.put("tags", DataNode.array());
        Schema.Obj root = new Schema.Obj("Root", "", List.of(
                new Schema.Field("rate", Schema.DECIMAL),
                new Schema.Field("mode", new Schema.Choice(List.of("a", "b"))),
                new Schema.Field("tags", new Schema.ListOf(Schema.TEXT, false)),
                new Schema.Field("modules", modules)), null, defaults);
        return new SchemaDocument(root, Map.of());
    }

    private static <W extends Widget> List<W> find(Widget widget, Class<W> type) {
        List<W> found = new ArrayList<>();
        if (type.isInstance(widget)) {
            found.add(type.cast(widget));
        }
        for (Widget child : widget.children()) {
            found.addAll(find(child, type));
        }
        return found;
    }

    @Test
    void showsDefaultsAndFallbacksUntilSet() {
        Source source = new Source();
        source.fallback.put("mode", DataNode.of("b"));
        SchemaForm form = new SchemaForm(document(), source);
        new UiRoot(form, null, HeadlessHost.INSTANCE).tick();
        assertEquals(DataNode.of(2.5), form.effective(List.of("rate")));
        assertEquals(DataNode.of("b"), form.effective(List.of("mode")));
        assertFalse(form.isSet(List.of("rate")));

        NumberField rate = find(form, NumberField.class).getFirst();
        rate.property().set(4.0);
        assertEquals(DataNode.of(4.0), source.value.get("rate"));
        assertTrue(form.isSet(List.of("rate")));
    }

    @Test
    void writingIntoAShownListCopiesItFirst() {
        Source source = new Source();
        DataNode inherited = DataNode.array();
        inherited.add(DataNode.of("x"));
        inherited.add(DataNode.of("y"));
        source.fallback.put("tags", inherited);
        SchemaForm form = new SchemaForm(document(), source);
        form.write(List.of("tags", "1"), DataNode.of("z"));
        DataNode tags = source.value.get("tags");
        assertNotNull(tags);
        assertEquals(List.of(DataNode.of("x"), DataNode.of("z")), tags.elements());
    }

    @Test
    void removingAnInheritedEntryWritesANull() {
        Source source = new Source();
        DataNode inherited = DataNode.object();
        inherited.put("a", DataNode.of("x"));
        source.fallback.put("tags", inherited);
        DataNode own = DataNode.object();
        own.put("b", DataNode.of("y"));
        source.value.put("tags", own);
        SchemaForm form = new SchemaForm(document(), source);
        form.remove(List.of("tags", "a"));
        form.remove(List.of("tags", "b"));
        DataNode tags = source.value.get("tags");
        assertTrue(tags.get("a").isNull());
        assertNull(tags.get("b"));
    }

    @Test
    void nestedObjectsTakeTheirOwnDefaults() {
        Source source = new Source();
        source.set(List.of("modules", "m"), DataNode.object());
        SchemaForm form = new SchemaForm(document(), source);
        assertEquals(DataNode.of(7L), form.effective(List.of("modules", "m", "speed")));
        assertNull(form.effective(List.of("modules", "other", "speed")));
    }

    @Test
    void problemsShowUnderTheirField() {
        Source source = new Source();
        SchemaForm form = new SchemaForm(document(), source);
        new UiRoot(form, null, HeadlessHost.INSTANCE).tick();
        assertTrue(find(form, Label.class).stream().anyMatch(label -> label.text().equals("too fast")));
    }

    @Test
    void prettyNames() {
        assertEquals("Light level", SchemaForm.pretty("light_level"));
        assertEquals("Boil temp", SchemaForm.pretty("boilTemp"));
        assertEquals("empiric:vent", SchemaForm.pretty("empiric:vent"));
    }

    @Test
    void inlineTupleRefOrBuilds() {
        Schema.Obj root = new Schema.Obj("Root", List.of(new Schema.Field("size", new Schema.RefOr("shapes", new Schema.Tuple(List.of(Schema.INT, Schema.INT))))));
        Source source = new Source();
        DataNode tuple = DataNode.array();
        tuple.add(DataNode.of(1L));
        tuple.add(DataNode.of(2L));
        source.set(List.of("size"), tuple);
        SchemaForm form = new SchemaForm(new SchemaDocument(root, Map.of()), source);
        new UiRoot(form, null, HeadlessHost.INSTANCE).tick();
        assertEquals(2, find(form, NumberField.class).size());
    }
}
