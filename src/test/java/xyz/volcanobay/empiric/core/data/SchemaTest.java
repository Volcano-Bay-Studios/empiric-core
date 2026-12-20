package xyz.volcanobay.empiric.core.data;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.data.schema.Schema;
import xyz.volcanobay.empiric.core.data.schema.SchemaContext;
import xyz.volcanobay.empiric.core.data.schema.SchemaDocument;
import xyz.volcanobay.empiric.core.data.spec.DefaultSpecs;
import xyz.volcanobay.empiric.core.data.value.Color;
import xyz.volcanobay.empiric.core.data.value.IntRange;
import xyz.volcanobay.empiric.core.data.value.WeightedList;
import xyz.volcanobay.empiric.core.entry.DataEntrySystem;
import xyz.volcanobay.empiric.core.entry.DataEntryType;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class SchemaTest {

    public enum Mode {
        PUSH,
        PULL
    }

    public interface Shape {
    }

    @SelfSpec
    public static class Circle implements Shape {

        @Data
        public double radius = 1;
    }

    @SelfSpec
    public static class Square implements Shape {

        @Data
        public int side = 2;
    }

    public record Settings(@Doc("How fast it pushes") @Range(min = 0, max = 10) double rate, Mode mode, @Data(aliases = "names") List<String> tags) {
    }

    @SelfSpec
    @Doc("A test machine")
    public static class Machine {

        @Data
        @Doc("Shown above the machine")
        public String label = "machine";

        @Data
        @Range(min = 1, max = 64)
        public int size = 4;

        @Data(optional = true)
        public Color tint;

        @Data
        public Settings settings = new Settings(5, Mode.PUSH, List.of());

        @Data
        public Map<String, Integer> counts = new LinkedHashMap<>();

        @Data
        public Set<Mode> modes = new HashSet<>();

        @Data
        public Shape shape = new Circle();

        @Data
        public IntRange spread = new IntRange(1, 3);

        @Data
        public WeightedList<String> loot = WeightedList.empty();

        @Data
        public int[] slots = new int[0];
    }

    private static final class TreeSpec implements Spec<Object> {

        @Override
        public void write(DataBuffer buffer, Object value, DataContext context) {
        }

        @Override
        public Object read(DataBuffer buffer, DataContext context) {
            return null;
        }

        @Override
        public Schema describe(SchemaContext context) {
            return new Schema.Obj("Tree", List.of(new Schema.Field("children", new Schema.ListOf(context.describe(this), false))));
        }
    }

    private static SpecRegistry registry() {
        SpecRegistry registry = new SpecRegistry();
        DefaultSpecs.register(registry);
        registry.polymorphic(Shape.class).register("circle", Circle.class).register("square", Square.class);
        return registry;
    }

    private static SchemaDocument document(SpecRegistry registry, Class<?> type) {
        return SchemaContext.document(registry.spec(type), registry.context(Encoding.KEYED));
    }

    private static Schema field(Schema.Obj object, String id) {
        Schema.Field field = object.field(id);
        assertNotNull(field, "no field " + id);
        return field.schema();
    }

    @Test
    void describesObjectFields() {
        Schema.Obj machine = assertInstanceOf(Schema.Obj.class, document(registry(), Machine.class).root());
        assertEquals("Machine", machine.name());
        assertEquals("A test machine", machine.doc());
        assertEquals(Schema.TEXT, field(machine, "label"));
        assertEquals("Shown above the machine", machine.field("label").doc());
        assertEquals(new Schema.Num(true, 1, 64), field(machine, "size"));
        assertEquals(new Schema.Nullable(new Schema.Text("color")), field(machine, "tint"));
        assertEquals(new Schema.MapOf(Schema.TEXT, Schema.INT.range(Integer.MIN_VALUE, Integer.MAX_VALUE)), field(machine, "counts"));
        assertEquals(new Schema.ListOf(new Schema.Choice(List.of("PUSH", "PULL")), true), field(machine, "modes"));
        assertEquals(new Schema.ListOf(Schema.INT, false), field(machine, "slots"));
        assertInstanceOf(Schema.Obj.class, field(machine, "spread"));
        Schema.ListOf loot = assertInstanceOf(Schema.ListOf.class, field(machine, "loot"));
        assertEquals(Schema.TEXT, field(assertInstanceOf(Schema.Obj.class, loot.element()), "value"));
    }

    @Test
    void describesRecordComponents() {
        Schema.Obj machine = assertInstanceOf(Schema.Obj.class, document(registry(), Machine.class).root());
        Schema.Obj settings = assertInstanceOf(Schema.Obj.class, field(machine, "settings"));
        assertEquals(new Schema.Num(false, 0, 10), field(settings, "rate"));
        assertEquals("How fast it pushes", settings.field("rate").doc());
        assertEquals(List.of("names"), settings.field("tags").aliases());
        assertEquals(new Schema.Choice(List.of("PUSH", "PULL")), field(settings, "mode"));
    }

    @Test
    void describesVariants() {
        Schema.Obj machine = assertInstanceOf(Schema.Obj.class, document(registry(), Machine.class).root());
        Schema.Variants shape = assertInstanceOf(Schema.Variants.class, field(machine, "shape"));
        assertEquals(Set.of("circle", "square"), shape.byId().keySet());
        assertEquals(Schema.DECIMAL, field(assertInstanceOf(Schema.Obj.class, shape.byId().get("circle")), "radius"));
    }

    @Test
    void writesDefaults() {
        Schema.Obj machine = assertInstanceOf(Schema.Obj.class, document(registry(), Machine.class).root());
        assertNotNull(machine.defaults());
        assertEquals("machine", machine.defaults().get("label").asString());
        assertEquals(4, machine.defaults().get("size").asNumber().intValue());
    }

    @Test
    void namesRecursiveTypes() {
        SchemaDocument document = SchemaContext.document(new TreeSpec(), registry().context(Encoding.KEYED));
        Schema.Named root = assertInstanceOf(Schema.Named.class, document.root());
        Schema.Obj node = assertInstanceOf(Schema.Obj.class, document.resolve(root));
        Schema.ListOf children = assertInstanceOf(Schema.ListOf.class, field(node, "children"));
        assertEquals(root, children.element());
    }

    @Test
    void roundTripsThroughJson() {
        SpecRegistry registry = registry();
        List<SchemaDocument> documents = List.of(document(registry, Machine.class), SchemaContext.document(new TreeSpec(), registry.context(Encoding.KEYED)));
        for (SchemaDocument document : documents) {
            assertEquals(document, SchemaDocument.fromNode(document.toNode()));
        }
    }

    @Test
    void entryTypesAddInheritanceAndReservedKeys() {
        SpecRegistry registry = registry();
        DataEntrySystem entries = new DataEntrySystem(registry);
        DataEntryType<Machine> type = entries.register(new DataEntryType<>("test:machines", Machine.class, "extra"));
        type.setInheritable(true);
        type.describeKey("extra", "Anything else", context -> Schema.BOOL);
        Schema.Obj root = assertInstanceOf(Schema.Obj.class, type.schema().root());
        assertEquals(new Schema.ListOf(new Schema.Ref("test:machines"), true), field(root, "parent"));
        assertEquals(Schema.BOOL, field(root, "abstract"));
        assertEquals(Schema.BOOL, field(root, "extra"));
        assertEquals("Anything else", root.field("extra").doc());
        assertEquals("machine", root.defaults().get("label").asString());
    }
}
