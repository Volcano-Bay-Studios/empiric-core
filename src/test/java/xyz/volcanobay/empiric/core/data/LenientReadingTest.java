package xyz.volcanobay.empiric.core.data;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.data.tree.DataNode;
import xyz.volcanobay.empiric.core.data.tree.TreeDataBuffer;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class LenientReadingTest {

    record Fields(int scriptFraction, String displayName) {
    }

    record Pair2(int a, int b) {
    }

    record Primary(int a, @Data(primary = true) int b) {
    }

    record Listed(List<String> items, int count) {
    }

    record Single(List<String> words, String[] array) {
    }

    record WithDefault(int a, int b) {

        static final WithDefault DEFAULT = new WithDefault(7, 8);
    }

    record Empties(Optional<String> note, List<String> words, Set<String> set, Map<String, Integer> map,
                   OptionalInt number, int count, boolean flag, String text) {
    }

    record Flag(boolean on) {
    }

    record Count(int count) {
    }

    record Soft(int a, int b) {
    }

    record Outer(Soft inner, int c) {
    }

    @SelfSpec
    public static class Bag {

        @Data
        public int scriptFraction;

        @Data
        public int other = 5;

        public Bag() {
        }
    }

    enum Mode {
        FAST_ONE,
        SlowTwo
    }

    enum Named {
        FIRST,
        SECOND;

        public String getSerializedName() {
            return name().equals("FIRST") ? "uno" : "light_two";
        }
    }

    private final SpecRegistry registry = TestJson.specs();

    private <T> T read(Class<T> type, String json) {
        return TestJson.read(registry, type, json);
    }

    @Test
    void keysIgnoreCaseUnderscoresAndDashes() {
        assertEquals(3, read(Fields.class, "{'scriptFraction': 3}").scriptFraction());
        assertEquals(3, read(Fields.class, "{'script_fraction': 3}").scriptFraction());
        assertEquals(3, read(Fields.class, "{'script-fraction': 3}").scriptFraction());
        assertEquals(3, read(Fields.class, "{'SCRIPT_FRACTION': 3}").scriptFraction());
        assertEquals("x", read(Fields.class, "{'display_name': 'x'}").displayName());
    }

    @Test
    void keysAlsoWorkOnObjectSpecs() {
        assertEquals(4, read(Bag.class, "{'script_fraction': 4}").scriptFraction);
        assertEquals(4, read(Bag.class, "{'script-fraction': 4}").scriptFraction);
        assertEquals(9, read(Bag.class, "{'OTHER': 9}").other);
    }

    @Test
    void enumsAcceptCaseAndSerializedNames() {
        Spec<Mode> modes = registry.spec(Mode.class);
        assertEquals(Mode.FAST_ONE, modes.fromKey("FAST_ONE"));
        assertEquals(Mode.FAST_ONE, modes.fromKey("fast_one"));
        assertEquals(Mode.FAST_ONE, modes.fromKey("fast-one"));
        assertEquals(Mode.SlowTwo, modes.fromKey("slowtwo"));
        assertEquals(Mode.SlowTwo, TestJson.read(registry, Mode.class, "'SLOWTWO'"));
        assertEquals(Named.FIRST, TestJson.read(registry, Named.class, "'uno'"));
        assertEquals(Named.SECOND, TestJson.read(registry, Named.class, "'light_two'"));
        assertEquals(Named.SECOND, TestJson.read(registry, Named.class, "'Light-Two'"));
        assertEquals(Named.FIRST, TestJson.read(registry, Named.class, "'first'"));
        DataException error = assertThrows(DataException.class, () -> TestJson.read(registry, Named.class, "'nope'"));
        assertTrue(error.getMessage().contains("FIRST") && error.getMessage().contains("uno") && error.getMessage().contains("SECOND"), error.getMessage());
    }

    @Test
    void enumsStillWriteTheirName() {
        assertEquals(DataNode.of("SlowTwo"), TestJson.write(registry, Mode.class, Mode.SlowTwo));
        assertEquals(DataNode.of("FIRST"), TestJson.write(registry, Named.class, Named.FIRST));
    }

    @Test
    void singleValueReadsAsList() {
        Single single = read(Single.class, "{'words': 'a', 'array': 'b'}");
        assertEquals(List.of("a"), single.words());
        assertEquals(1, single.array().length);
        assertEquals("b", single.array()[0]);
        assertEquals(List.of("a", "b"), read(Single.class, "{'words': ['a', 'b']}").words());
    }

    @Test
    void booleanWords() {
        for (String yes : List.of("true", "'yes'", "'ON'", "'1'", "' True '", "1")) {
            assertTrue(read(Flag.class, "{'on': " + yes + "}").on(), yes);
        }
        for (String no : List.of("false", "'no'", "'Off'", "'0'", "0")) {
            assertFalse(read(Flag.class, "{'on': " + no + "}").on(), no);
        }
        assertThrows(DataException.class, () -> read(Flag.class, "{'on': 'maybe'}"));
    }

    @Test
    void numberStringsAllowSeparatorsAndSpaces() {
        assertEquals(1000, read(Count.class, "{'count': '1_000'}").count());
        assertEquals(7, read(Count.class, "{'count': ' 7 '}").count());
    }

    @Test
    void recordsReadFromArrays() {
        assertEquals(new Pair2(1, 5), read(Pair2.class, "[1, 5]"));
        assertEquals(new Pair2(1, 0), read(Pair2.class, "[1]"));
        assertThrows(DataException.class, () -> read(Pair2.class, "[1, 2, 3]"));
        Listed listed = read(Listed.class, "['a', 'b']");
        assertEquals(List.of("a", "b"), listed.items());
        assertEquals(0, listed.count());
    }

    @Test
    void recordsReadFromScalars() {
        assertEquals(new Pair2(5, 0), read(Pair2.class, "5"));
        assertEquals(new Primary(0, 5), read(Primary.class, "5"));
        assertEquals(new Count(3), read(Count.class, "3"));
        assertEquals(new Primary(1, 2), read(Primary.class, "[1, 2]"));
    }

    @Test
    void missingComponentsTakeTheDeclaredDefault() {
        assertEquals(new WithDefault(1, 8), read(WithDefault.class, "{'a': 1}"));
        assertEquals(WithDefault.DEFAULT, read(WithDefault.class, "{}"));
    }

    @Test
    void missingComponentsTakeEmptyValues() {
        Empties empties = read(Empties.class, "{}");
        assertEquals(Optional.empty(), empties.note());
        assertEquals(List.of(), empties.words());
        assertEquals(Set.of(), empties.set());
        assertEquals(Map.of(), empties.map());
        assertEquals(OptionalInt.empty(), empties.number());
        assertEquals(0, empties.count());
        assertFalse(empties.flag());
        assertNull(empties.text());
    }

    @Test
    void updateKeepsComponentsOfTheExistingRecord() {
        Spec<Soft> spec = registry.spec(Soft.class);
        Soft updated = spec.update(TreeDataBuffer.reader(TestJson.parse("{'b': 9}")), new Soft(4, 5), registry.context(Encoding.KEYED));
        assertEquals(new Soft(4, 9), updated);
    }

    @Test
    void problemsKeepTheDefaultAndAreReported() {
        List<String> problems = new ArrayList<>();
        DataContext context = registry.context(Encoding.KEYED).with(DataContext.PROBLEMS, problems);
        Soft soft = registry.spec(Soft.class).read(TreeDataBuffer.reader(TestJson.parse("{'a': 'x', 'b': 2}")), context);
        assertEquals(new Soft(0, 2), soft);
        assertEquals(1, problems.size());
        assertTrue(problems.get(0).startsWith("a: "), problems.get(0));
    }

    @Test
    void problemsHavePaths() {
        List<String> problems = new ArrayList<>();
        DataContext context = registry.context(Encoding.KEYED).with(DataContext.PROBLEMS, problems);
        Outer outer = registry.spec(Outer.class).read(TreeDataBuffer.reader(TestJson.parse("{'inner': {'a': 1, 'b': 'bad'}, 'c': 3}")), context);
        assertEquals(new Outer(new Soft(1, 0), 3), outer);
        assertEquals(1, problems.size());
        assertTrue(problems.get(0).startsWith("inner.b: "), problems.get(0));
    }

    @Test
    void problemsAlsoWorkOnObjectSpecs() {
        List<String> problems = new ArrayList<>();
        DataContext context = registry.context(Encoding.KEYED).with(DataContext.PROBLEMS, problems);
        Bag bag = registry.spec(Bag.class).read(TreeDataBuffer.reader(TestJson.parse("{'scriptFraction': 'x', 'other': 2}")), context);
        assertEquals(0, bag.scriptFraction);
        assertEquals(2, bag.other);
        assertEquals(1, problems.size());
        assertTrue(problems.get(0).startsWith("scriptFraction: "), problems.get(0));
    }

    @Test
    void withoutACollectorABadFieldFails() {
        assertThrows(DataException.class, () -> read(Soft.class, "{'a': 'x'}"));
    }

    @Test
    void binaryKeyedSavesStillRoundTrip() {
        ByteArrayDataBuffer buffer = new ByteArrayDataBuffer();
        Fields original = new Fields(3, "name");
        registry.spec(Fields.class).write(buffer, original, registry.context(Encoding.KEYED));
        Fields loaded = registry.spec(Fields.class).read(new ByteArrayDataBuffer(buffer.toByteArray()), registry.context(Encoding.KEYED));
        assertEquals(original, loaded);
    }

    @Test
    void structuredWritesKeepTheirForm() {
        DataNode node = TestJson.write(registry, Fields.class, new Fields(3, "name"));
        assertEquals(TestJson.parse("{'scriptFraction': 3, 'displayName': 'name'}"), node);
        assertEquals(TestJson.parse("{'a': 1, 'b': 2}"), TestJson.write(registry, Soft.class, new Soft(1, 2)));
    }
}
