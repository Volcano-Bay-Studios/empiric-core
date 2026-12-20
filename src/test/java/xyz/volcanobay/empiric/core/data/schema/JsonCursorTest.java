package xyz.volcanobay.empiric.core.data.schema;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsonCursorTest {

    private static JsonCursor.Result at(String text) {
        return JsonCursor.at(text, text.length());
    }

    @Test
    void emptyTextIsRootValue() {
        JsonCursor.Result result = at("");
        assertEquals(List.of(), result.path());
        assertFalse(result.key());
        assertEquals("", result.partial());
    }

    @Test
    void keyPositionsInObjects() {
        JsonCursor.Result open = at("{");
        assertEquals(List.of(), open.path());
        assertTrue(open.key());

        JsonCursor.Result quoted = at("{\"na");
        assertTrue(quoted.key());
        assertEquals("na", quoted.partial());

        JsonCursor.Result bare = at("{\"a\": 1, na");
        assertTrue(bare.key());
        assertEquals("na", bare.partial());

        JsonCursor.Result afterComma = at("{\"a\": 1,\n  \"");
        assertTrue(afterComma.key());
        assertEquals("", afterComma.partial());
    }

    @Test
    void valuePositionsAfterColon() {
        JsonCursor.Result bare = at("{\"mode\": ");
        assertFalse(bare.key());
        assertEquals(List.of("mode"), bare.path());

        JsonCursor.Result quoted = at("{\"mode\": \"fa");
        assertFalse(quoted.key());
        assertEquals(List.of("mode"), quoted.path());
        assertEquals("fa", quoted.partial());

        JsonCursor.Result typed = at("{\"mode\": tr");
        assertEquals("tr", typed.partial());
    }

    @Test
    void nestedObjectsAndArrays() {
        JsonCursor.Result nested = at("{\"a\": {\"b\": [1, {\"c\": ");
        assertFalse(nested.key());
        assertEquals(List.of("a", "b", "1", "c"), nested.path());

        JsonCursor.Result inKey = at("{\"a\": {\"b\": [1, {\"");
        assertTrue(inKey.key());
        assertEquals(List.of("a", "b", "1"), inKey.path());

        JsonCursor.Result element = at("{\"list\": [\"x\", \"y\", \"z");
        assertFalse(element.key());
        assertEquals(List.of("list", "2"), element.path());
        assertEquals("x", element.tags().get(1));
        assertEquals("z", element.partial());
    }

    @Test
    void closedContainersAreLeft() {
        JsonCursor.Result result = at("{\"a\": {\"x\": 1}, \"b\": [1, 2], ");
        assertTrue(result.key());
        assertEquals(List.of(), result.path());
        JsonCursor.Result after = at("{\"a\": {\"x\": 1}, \"b\": ");
        assertEquals(List.of("b"), after.path());
    }

    @Test
    void stringsWithBracketsAndEscapesDoNotConfuse() {
        JsonCursor.Result result = at("{\"a\": \"}{,[\\\"\", \"b\": ");
        assertFalse(result.key());
        assertEquals(List.of("b"), result.path());
    }

    @Test
    void cursorInTheMiddleIgnoresTheRest() {
        String text = "{\"a\": 1, \"bb\": 2}";
        JsonCursor.Result result = JsonCursor.at(text, text.indexOf("bb") + 1);
        assertTrue(result.key());
        assertEquals("b", result.partial());
        assertEquals(List.of(), result.path());
    }

    @Test
    void walksSchemas() {
        Schema inner = new Schema.Obj("inner", List.of(new Schema.Field("size", Schema.INT)));
        Schema.Obj root = new Schema.Obj("root", List.of(
                new Schema.Field("mode", new Schema.Choice(List.of("a", "b"))),
                new Schema.Field("items", new Schema.ListOf(new Schema.Named("inner"), false)),
                new Schema.Field("map", new Schema.MapOf(new Schema.Ref("x"), new Schema.Nullable(Schema.BOOL))),
                new Schema.Field("pair", new Schema.Tuple(List.of(Schema.BOOL, Schema.TEXT))),
                new Schema.Field("kind", new Schema.Variants(Map.of("one", Schema.BOOL)))));
        SchemaDocument document = new SchemaDocument(root, Map.of("inner", inner));
        assertEquals(root, JsonCursor.schemaAt(document, List.of()));
        assertEquals(new Schema.Choice(List.of("a", "b")), JsonCursor.schemaAt(document, List.of("mode")));
        assertEquals(inner, JsonCursor.schemaAt(document, List.of("items", "3")));
        assertEquals(Schema.INT, JsonCursor.schemaAt(document, List.of("items", "0", "size")));
        assertEquals(Schema.BOOL, JsonCursor.schemaAt(document, List.of("map", "k")));
        assertEquals(Schema.TEXT, JsonCursor.schemaAt(document, List.of("pair", "1")));
        assertNull(JsonCursor.schemaAt(document, List.of("pair", "2")));
        assertNull(JsonCursor.schemaAt(document, List.of("missing")));
        assertEquals(new Schema.Choice(List.of("one")), JsonCursor.schemaAt(document, List.of("kind", "0")));
        assertEquals(Schema.BOOL, JsonCursor.schemaAt(document, List.of("kind", "1"), Arrays.asList(null, "one")));
        assertNull(JsonCursor.schemaAt(document, List.of("kind", "1")));
    }

    @Test
    void listsKeysAlreadyWritten() {
        String text = "{\"a\": {\"x\": 1}, \"b\": [\"k\": 1], \"c";
        assertEquals(List.of("a", "b"), JsonCursor.keysAround(text, text.length()));
        String middle = "{\"a\": 1, \"bb\": 2, \"c\": 3}";
        assertEquals(List.of("a", "c"), JsonCursor.keysAround(middle, middle.indexOf("bb") + 1));
        assertEquals(List.of(), JsonCursor.keysAround("[\"a\": 1, ", 9));
    }
}
