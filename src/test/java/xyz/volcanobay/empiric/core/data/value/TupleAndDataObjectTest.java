package xyz.volcanobay.empiric.core.data.value;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.data.*;
import xyz.volcanobay.empiric.core.data.tree.DataNode;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class TupleAndDataObjectTest {

    record Stacks(@Data(names = {"item", "count"}) Pair<String, Integer> named, Pair<String, Integer> plain,
                  Triple<Integer, String, Boolean> three) {
    }

    record BadNames(@Data(names = {"one", "two", "three"}) Pair<String, Integer> pair) {
    }

    record WithExtra(int id, DataObject extra) {
    }

    @SelfSpec
    public static class Holder {

        @Data(names = {"x", "y"})
        public Pair<Integer, Integer> point;

        @Data
        public DataObject extra = DataObject.EMPTY;

        public Holder() {
        }
    }

    private final SpecRegistry registry = TestJson.specs();

    private <T> T read(Class<T> type, String json) {
        return TestJson.read(registry, type, json);
    }

    @Test
    void pairReadsFromArraysAndObjects() {
        Pair<?, ?> expected = new Pair<>("a", 3);
        assertEquals(expected, read(Stacks.class, "{'plain': ['a', 3]}").plain());
        assertEquals(expected, read(Stacks.class, "{'plain': {'first': 'a', 'second': 3}}").plain());
        assertEquals(expected, read(Stacks.class, "{'plain': {'FIRST': 'a', 'second': 3}}").plain());
        assertEquals(expected, read(Stacks.class, "{'plain': {'x': 'a', 'y': 3}}").plain());
    }

    @Test
    void pairReadsNamedParts() {
        Pair<?, ?> expected = new Pair<>("a", 3);
        assertEquals(expected, read(Stacks.class, "{'named': {'item': 'a', 'count': 3}}").named());
        assertEquals(expected, read(Stacks.class, "{'named': ['a', 3]}").named());
        assertEquals(expected, read(Stacks.class, "{'named': {'first': 'a', 'second': 3}}").named());
        assertEquals(expected, read(Stacks.class, "{'named': {'other': 'a', 'keys': 3}}").named());
    }

    @Test
    void tripleReads() {
        Triple<?, ?, ?> expected = new Triple<>(1, "b", true);
        assertEquals(expected, read(Stacks.class, "{'three': [1, 'b', true]}").three());
        assertEquals(expected, read(Stacks.class, "{'three': {'first': 1, 'second': 'b', 'third': true}}").three());
        assertEquals(expected, read(Stacks.class, "{'three': {'p': 1, 'q': 'b', 'r': true}}").three());
    }

    @Test
    void tuplesRejectBadInput() {
        assertThrows(DataException.class, () -> read(Stacks.class, "{'plain': ['a']}"));
        assertThrows(DataException.class, () -> read(Stacks.class, "{'plain': ['a', 1, 2]}"));
        assertThrows(DataException.class, () -> read(Stacks.class, "{'plain': {'only': 'a'}}"));
        assertThrows(DataException.class, () -> read(Stacks.class, "{'plain': 'a'}"));
        assertThrows(DataException.class, () -> read(BadNames.class, "{'pair': ['a', 1]}"));
    }

    @Test
    void tuplesWriteNamesOrArrays() {
        Stacks stacks = new Stacks(new Pair<>("a", 3), new Pair<>("b", 4), new Triple<>(1, "c", false));
        DataNode node = TestJson.write(registry, Stacks.class, stacks);
        assertEquals(TestJson.parse("{'item': 'a', 'count': 3}"), node.get("named"));
        assertEquals(TestJson.parse("['b', 4]"), node.get("plain"));
        assertEquals(TestJson.parse("[1, 'c', false]"), node.get("three"));
        assertEquals(stacks, TestJson.read(registry, Stacks.class, node));
        assertEquals(stacks, TestJson.packedRoundTrip(registry, Stacks.class, stacks));
    }

    @Test
    void namesWorkOnObjectSpecFields() {
        Holder holder = read(Holder.class, "{'point': {'x': 1, 'y': 2}}");
        assertEquals(new Pair<>(1, 2), holder.point);
        assertEquals(TestJson.parse("{'x': 1, 'y': 2}"), TestJson.write(registry, Holder.class, holder).get("point"));
    }

    @Test
    void dataObjectGetters() {
        DataObject object = read(DataObject.class, "{'count': 3, 'big': 5000000000, 'ratio': 0.5, 'on': true, 'name': 'x', 'script_fraction': 7, 'nothing': null}");
        assertTrue(object.has("count"));
        assertFalse(object.has("missing"));
        assertFalse(object.has("nothing"));
        assertEquals(Set.of("count", "big", "ratio", "on", "name", "script_fraction", "nothing"), object.keys());
        assertEquals(3, object.getInt("count", 0));
        assertEquals(9, object.getInt("missing", 9));
        assertEquals(5000000000L, object.getLong("big", 0));
        assertEquals(0.5, object.getDouble("ratio", 0));
        assertTrue(object.getBoolean("on", false));
        assertEquals("x", object.getString("name", "d"));
        assertEquals("d", object.getString("missing", "d"));
        assertEquals(7, object.getInt("scriptFraction", 0));
        assertEquals(1, object.getInt("nothing", 1));
    }

    @Test
    void dataObjectNestedAndTypedValues() {
        DataObject object = read(DataObject.class, "{'range': '1..5', 'tint': '#FF0000', 'words': ['a', 'b'], 'one': 'z', 'inner': {'depth': 2, 'chance': '50%'}}");
        assertEquals(new IntRange(1, 5), object.get("range", IntRange.class));
        assertEquals(new Color(0xFFFF0000), object.get("tint", Color.class));
        assertEquals(IntRange.ANY, object.get("missing", IntRange.class, IntRange.ANY));
        assertNull(object.get("missing", IntRange.class));
        assertEquals(List.of("a", "b"), object.getList("words", String.class));
        assertEquals(List.of("z"), object.getList("one", String.class));
        assertEquals(List.of(), object.getList("missing", String.class));
        DataObject inner = object.getObject("inner");
        assertEquals(2, inner.getInt("depth", 0));
        assertEquals(new Chance(0.5), inner.get("chance", Chance.class));
        assertSame(DataObject.EMPTY, object.getObject("missing"));
    }

    @Test
    void dataObjectErrorsNameTheKey() {
        DataObject object = read(DataObject.class, "{'count': 'many', 'range': 'abc', 'inner': 3}");
        DataException count = assertThrows(DataException.class, () -> object.getInt("count", 0));
        assertTrue(count.getMessage().contains("count"), count.getMessage());
        DataException range = assertThrows(DataException.class, () -> object.get("range", IntRange.class));
        assertTrue(range.getMessage().contains("range"), range.getMessage());
        assertThrows(DataException.class, () -> object.getObject("inner"));
        assertThrows(DataException.class, () -> read(DataObject.class, "[1, 2]"));
    }

    @Test
    void dataObjectEqualityAndForms() {
        DataObject first = read(DataObject.class, "{'a': 1, 'b': ['x', {'c': null}]}");
        DataObject second = read(DataObject.class, "{'a': 1, 'b': ['x', {'c': null}]}");
        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
        assertNotEquals(first, read(DataObject.class, "{'a': 2}"));
        assertEquals(DataObject.EMPTY, read(DataObject.class, "{}"));
        assertEquals(first.node(), TestJson.write(registry, DataObject.class, first));
    }

    @Test
    void dataObjectPacksEverything() {
        DataObject object = read(DataObject.class, "{'a': 1, 'big': 5000000000, 'neg': -4, 'f': 0.25, 's': 'text', 'on': false, 'n': null, 'list': [1, 'two', [3], {'k': 4}], 'inner': {'x': {}}}");
        DataObject loaded = TestJson.packedRoundTrip(registry, DataObject.class, object);
        assertEquals(object, loaded);
        assertEquals(DataObject.EMPTY, TestJson.packedRoundTrip(registry, DataObject.class, DataObject.EMPTY));
        assertEquals(5, loaded.getObject("inner").getObject("x").getInt("missing", 5));
    }

    @Test
    void dataObjectInRecordsAndClasses() {
        WithExtra extra = read(WithExtra.class, "{'id': 1, 'extra': {'range': [2, 3]}}");
        assertEquals(new IntRange(2, 3), extra.extra().get("range", IntRange.class));
        assertEquals(DataObject.EMPTY, read(WithExtra.class, "{'id': 1}").extra());
        Holder holder = read(Holder.class, "{'extra': {'tint': 'red'}}");
        assertEquals(new Color(0xFFFF0000), holder.extra.get("tint", Color.class));
    }
}
