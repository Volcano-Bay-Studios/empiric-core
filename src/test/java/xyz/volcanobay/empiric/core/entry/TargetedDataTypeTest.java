package xyz.volcanobay.empiric.core.entry;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.data.Data;
import xyz.volcanobay.empiric.core.data.SpecRegistry;
import xyz.volcanobay.empiric.core.data.tree.DataNode;

import java.util.*;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class TargetedDataTypeTest {

    static final Map<String, Set<String>> TAGS = new LinkedHashMap<>();

    static final DataTarget<String> WORDS = new WordTarget("words");
    static final DataTarget<String> COLORS = new WordTarget("colors");
    static final DataTarget<String> NAMES = new NameTarget();

    private final List<String> warnings = new ArrayList<>();
    private DataEntrySystem system;

    @BeforeEach
    void setUp() {
        TAGS.clear();
        warnings.clear();
        system = new DataEntrySystem(new SpecRegistry());
    }

    private Type type(String id, DataTarget<?>... targets) {
        return system.register(new Type(id, targets));
    }

    private static DataNode entry(int amount, int priority, Object... keysAndValues) {
        DataNode node = DataNode.object();
        node.put("amount", DataNode.of(amount));
        if (priority != 0) {
            node.put("priority", DataNode.of(priority));
        }
        for (int i = 0; i < keysAndValues.length; i += 2) {
            node.put((String) keysAndValues[i], list((String[]) keysAndValues[i + 1]));
        }
        return node;
    }

    private static DataNode list(String... values) {
        if (values.length == 1) {
            return DataNode.of(values[0]);
        }
        DataNode array = DataNode.array();
        for (String value : values) {
            array.add(DataNode.of(value));
        }
        return array;
    }

    private static Map<String, DataNode> files(Object... idsAndNodes) {
        Map<String, DataNode> files = new LinkedHashMap<>();
        for (int i = 0; i < idsAndNodes.length; i += 2) {
            files.put((String) idsAndNodes[i], (DataNode) idsAndNodes[i + 1]);
        }
        return files;
    }

    @Test
    void highestPriorityWins() {
        Type type = type("test:priority", WORDS);
        type.load(files("a", entry(1, 0, "words", new String[]{"apple"}), "b", entry(2, 5, "words", new String[]{"apple"})));
        assertEquals(2, type.get(WORDS, "apple").amount);
    }

    @Test
    void exactBeatsTagAtTheSamePriority() {
        TAGS.put("fruit", Set.of("apple", "pear"));
        Type type = type("test:exact", WORDS);
        type.load(files("a", entry(1, 0, "words", new String[]{"#fruit"}), "z", entry(2, 0, "words", new String[]{"apple"})));
        assertEquals(2, type.get(WORDS, "apple").amount);
        assertEquals(1, type.get(WORDS, "pear").amount);
    }

    @Test
    void priorityBeatsSpecificity() {
        TAGS.put("fruit", Set.of("apple"));
        Type type = type("test:order", WORDS);
        type.load(files("a", entry(1, 3, "words", new String[]{"#fruit"}), "b", entry(2, 0, "words", new String[]{"apple"})));
        assertEquals(1, type.get(WORDS, "apple").amount);
    }

    @Test
    void entryIdBreaksTies() {
        Type type = type("test:ties", WORDS);
        type.load(files("b", entry(2, 0, "words", new String[]{"apple"}), "a", entry(1, 0, "words", new String[]{"apple"})));
        assertEquals(1, type.get(WORDS, "apple").amount);
    }

    @Test
    void anEntryCanListSeveralTargets() {
        Type type = type("test:multi", WORDS, COLORS);
        type.load(files("a", entry(7, 0, "words", new String[]{"apple", "pear"}, "colors", new String[]{"red"})));
        assertEquals(7, type.get(WORDS, "pear").amount);
        assertEquals(7, type.get(COLORS, "red").amount);
        assertSame(type.defaultValue(), type.get(COLORS, "apple"));
        assertEquals("a", type.findEntry(WORDS, "apple").id());
    }

    @Test
    void anEntryWithoutTargetKeysIsSkipped() {
        Type type = type("test:none", WORDS);
        type.load(files("a", entry(7, 0)));
        assertSame(type.defaultValue(), type.get(WORDS, "apple"));
        assertEquals(1, type.entries().size());
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0).contains("doesn't list any"));
    }

    @Test
    void unknownSelectorsWarnAndAreSkipped() {
        Type type = type("test:unknown", WORDS);
        type.load(files("a", entry(7, 0, "words", new String[]{"apple", "?bad"})));
        assertEquals(7, type.get(WORDS, "apple").amount);
        assertSame(type.defaultValue(), type.get(WORDS, "?bad"));
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0).contains("?bad"));
    }

    @Test
    void undeclaredTargetsAreRejected() {
        Type type = type("test:undeclared", WORDS);
        assertThrows(IllegalArgumentException.class, () -> type.get(COLORS, "red"));
    }

    @Test
    void reloadingClearsCachedTagMatches() {
        TAGS.put("fruit", Set.of("apple"));
        Type type = type("test:reload", WORDS);
        type.load(files("a", entry(1, 0, "words", new String[]{"#fruit"})));
        assertEquals(1, type.get(WORDS, "apple").amount);
        TAGS.put("fruit", Set.of("pear"));
        assertEquals(1, type.get(WORDS, "apple").amount);
        type.clearCaches();
        assertSame(type.defaultValue(), type.get(WORDS, "apple"));
        TAGS.put("fruit", Set.of("apple"));
        type.load(files("a", entry(2, 0, "words", new String[]{"#fruit"})));
        assertEquals(2, type.get(WORDS, "apple").amount);
        TAGS.put("fruit", Set.of());
        TargetedDataType.clearAllCaches();
        assertSame(type.defaultValue(), type.get(WORDS, "apple"));
    }

    @Test
    void uncacheableTargetsAreAskedEveryTime() {
        Type type = type("test:names", NAMES);
        type.load(files("a", entry(4, 0, "names", new String[]{"alice"})));
        assertEquals(4, type.get(NAMES, "ALICE").amount);
        assertSame(type.defaultValue(), type.get(NAMES, "bob"));
        assertEquals(4, type.get(NAMES, "Alice").amount);
    }

    @Test
    void indexedAndScannedRulesKeepTheirOrder() {
        TAGS.put("fruit", Set.of("apple"));
        Type type = type("test:index", WORDS);
        type.load(files("a", entry(1, 2, "words", new String[]{"#fruit"}), "b", entry(2, 1, "words", new String[]{"apple"}), "c", entry(3, 3, "words", new String[]{"pear"})));
        assertEquals(1, type.get(WORDS, "apple").amount);
        assertEquals(3, type.get(WORDS, "pear").amount);
    }

    @Test
    void reservedKeysAreTheTargetKeysAndPriority() {
        Type type = type("test:reserved", WORDS, COLORS);
        assertEquals(Set.of("words", "colors", "priority"), type.reserved());
    }

    public static final class Amount {

        @Data
        public int amount;
    }

    final class Type extends TargetedDataType<Amount> {

        Type(String id, DataTarget<?>... targets) {
            super(id, Amount.class, Amount::new, targets);
        }

        @Override
        protected void warn(String message) {
            warnings.add(message);
        }
    }

    record WordTarget(String key) implements DataTarget<String> {

        @Override
            public boolean cacheable() {
                return true;
            }

            @Override
            public Object keyOf(String candidate) {
                return candidate;
            }

            @Override
            public List<Selector<String>> compile(String typeId, String entryId, DataNode selectors, Consumer<String> warnings) {
                List<Selector<String>> compiled = new ArrayList<>();
                for (DataNode node : selectors.elementsOrSelf()) {
                    String value = node.asString();
                    if (value.startsWith("#")) {
                        String tag = value.substring(1);
                        compiled.add(new Selector<>() {
                            @Override
                            public boolean matches(String candidate) {
                                return TAGS.getOrDefault(tag, Set.of()).contains(candidate);
                            }

                            @Override
                            public int specificity() {
                                return TAG;
                            }
                        });
                    } else if (value.startsWith("?")) {
                        warnings.accept(typeId + " entry " + entryId + " lists the unknown word " + value);
                    } else {
                        compiled.add(new Selector<>() {
                            @Override
                            public boolean matches(String candidate) {
                                return candidate.equals(value);
                            }

                            @Override
                            public int specificity() {
                                return EXACT;
                            }

                            @Override
                            public Set<Object> exactKeys() {
                                return Set.of(value);
                            }
                        });
                    }
                }
                return compiled;
            }
        }

    static final class NameTarget implements DataTarget<String> {

        @Override
        public String key() {
            return "names";
        }

        @Override
        public List<Selector<String>> compile(String typeId, String entryId, DataNode selectors, Consumer<String> warnings) {
            List<Selector<String>> compiled = new ArrayList<>();
            for (DataNode node : selectors.elementsOrSelf()) {
                String name = node.asString();
                compiled.add(new Selector<>() {
                    @Override
                    public boolean matches(String candidate) {
                        return candidate.equalsIgnoreCase(name);
                    }

                    @Override
                    public int specificity() {
                        return EXACT;
                    }
                });
            }
            return compiled;
        }
    }
}
