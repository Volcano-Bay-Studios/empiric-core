package xyz.volcanobay.empiric.core.data;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.data.schema.JsonCursor;
import xyz.volcanobay.empiric.core.data.schema.Schema;
import xyz.volcanobay.empiric.core.data.schema.SchemaContext;
import xyz.volcanobay.empiric.core.data.schema.SchemaDocument;
import xyz.volcanobay.empiric.core.data.schema.SchemaNodes;
import xyz.volcanobay.empiric.core.data.spec.RefOrSpecs;
import xyz.volcanobay.empiric.core.data.tree.DataNode;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RefOrSpecsTest {

    record Shape(int size) {
    }

    record ShapeRef(String ref, Shape inline) {
    }

    public static class Light {
        @Data
        public int range = 8;
    }

    record LightRef(String ref, Light inline) {
    }

    private final SpecRegistry registry = TestJson.specs();

    RefOrSpecsTest() {
        registry.register(RefOrSpecs.factory(ShapeRef.class, Shape.class, "test:shapes", ShapeRef::new, ShapeRef::ref, ShapeRef::inline));
        registry.register(RefOrSpecs.factory(LightRef.class, Light.class, "test:lights", LightRef::new, LightRef::ref, LightRef::inline));
    }

    @Test
    void readsAPlainDataClassInline() {
        LightRef read = TestJson.read(registry, LightRef.class, "{'range': 3}");
        assertNull(read.ref());
        assertEquals(3, read.inline().range);
        assertEquals("test:dim", TestJson.read(registry, LightRef.class, "'test:dim'").ref());
    }

    @Test
    void readsAString() {
        ShapeRef read = TestJson.read(registry, ShapeRef.class, "'test:round'");
        assertEquals("test:round", read.ref());
        assertNull(read.inline());
    }

    @Test
    void readsAnObject() {
        ShapeRef read = TestJson.read(registry, ShapeRef.class, "{'size': 4}");
        assertNull(read.ref());
        assertEquals(new Shape(4), read.inline());
    }

    @Test
    void writesBothWays() {
        assertEquals(DataNode.of("test:round"), TestJson.write(registry, ShapeRef.class, new ShapeRef("test:round", null)));
        assertEquals(TestJson.parse("{'size': 3}"), TestJson.write(registry, ShapeRef.class, new ShapeRef(null, new Shape(3))));
    }

    @Test
    void packedRoundTrips() {
        ShapeRef ref = new ShapeRef("test:round", null);
        ShapeRef inline = new ShapeRef(null, new Shape(7));
        assertEquals(ref, TestJson.packedRoundTrip(registry, ShapeRef.class, ref));
        assertEquals(inline, TestJson.packedRoundTrip(registry, ShapeRef.class, inline));
    }

    @Test
    void describesAsRefOr() {
        SchemaDocument document = SchemaContext.document(registry.spec(ShapeRef.class), registry.context(Encoding.KEYED));
        Schema.RefOr refOr = assertInstanceOf(Schema.RefOr.class, document.root());
        assertEquals("test:shapes", refOr.registry());
        assertInstanceOf(Schema.Obj.class, document.resolve(refOr.inline()));
        assertEquals(refOr, SchemaNodes.read(SchemaNodes.write(refOr)));
    }

    @Test
    void cursorWalksIntoTheInlineValue() {
        Schema.Obj inline = new Schema.Obj("shape", List.of(new Schema.Field("size", Schema.INT)));
        SchemaDocument document = new SchemaDocument(new Schema.RefOr("test:shapes", inline), java.util.Map.of());
        assertEquals(Schema.INT, JsonCursor.schemaAt(document, List.of("size")));
    }
}
