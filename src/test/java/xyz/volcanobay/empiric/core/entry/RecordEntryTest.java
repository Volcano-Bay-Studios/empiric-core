package xyz.volcanobay.empiric.core.entry;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.data.Data;
import xyz.volcanobay.empiric.core.data.SelfSpec;
import xyz.volcanobay.empiric.core.data.TestJson;
import xyz.volcanobay.empiric.core.data.tree.DataNode;
import xyz.volcanobay.empiric.core.data.value.*;

import java.util.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RecordEntryTest {

    enum Mode {
        ALPHA,
        BETA_TWO
    }

    record Limits(int min, int max, String label) {

        static final Limits DEFAULT = new Limits(1, 10, "none");
    }

    record Plain(int a, List<String> tags) {
    }

    record Rule(Mode mode, IntRange deaths, Chance chance, Color tint, Ticks cooldown, List<String> words,
                WeightedList<String> lines, @Data(names = {"item", "count"}) Pair<String, Integer> pair,
                Optional<String> note, DataObject extra) {
    }

    @SelfSpec
    public static class Settings {

        @Data
        public int level = 3;

        public Settings() {
        }
    }

    private final DataEntrySystem system = new DataEntrySystem(TestJson.specs());

    private DataNode json(String text) {
        return TestJson.parse(text);
    }

    @Test
    void missingKeysTakeTheDeclaredDefault() {
        DataEntryType<Limits> type = system.register(new DataEntryType<>("test:limits", Limits.class));
        assertEquals(Limits.DEFAULT, type.defaultValue());
        assertEquals(new Limits(1, 5, "none"), type.parse("a", json("{'max': 5}")).value());
        assertEquals(Limits.DEFAULT, type.parse("a", json("{}")).value());
    }

    @Test
    void missingKeysTakeComponentDefaultsWithoutDeclaredOne() {
        DataEntryType<Plain> type = system.register(new DataEntryType<>("test:plain", Plain.class));
        assertEquals(new Plain(2, List.of()), type.parse("a", json("{'a': 2}")).value());
    }

    @Test
    void suppliedDefaultsAreOverlaid() {
        DataEntryType<Limits> type = system.register(new DataEntryType<>("test:supplied", Limits.class, () -> new Limits(0, 0, "x")));
        assertEquals(new Limits(0, 7, "x"), type.parse("a", json("{'max': 7}")).value());
    }

    @Test
    void classesUseTheirConstructor() {
        DataEntryType<Settings> type = system.register(new DataEntryType<>("test:settings", Settings.class));
        assertEquals(3, type.defaultValue().level);
        assertEquals(3, type.parse("a", json("{}")).value().level);
        assertEquals(8, type.parse("a", json("{'level': 8}")).value().level);
    }

    @Test
    void reservedKeysAreSplitOff() {
        DataEntryType<Limits> type = system.register(new DataEntryType<>("test:reserved", Limits.class, "priority"));
        DataEntry<Limits> entry = type.parse("a", json("{'priority': 4, 'min': 2}"));
        assertEquals(new Limits(2, 10, "none"), entry.value());
        assertEquals(json("{'priority': 4}"), entry.extras());
    }

    @Test
    void aBadFieldIsASoftProblem() {
        DataEntryType<Limits> type = system.register(new DataEntryType<>("test:soft", Limits.class));
        Map<String, DataNode> files = new LinkedHashMap<>();
        files.put("good", json("{'min': 2}"));
        files.put("soft", json("{'min': 'abc', 'max': 5}"));
        Map<String, Exception> errors = type.load(files);
        assertTrue(errors.isEmpty(), errors.toString());
        assertEquals(new Limits(1, 5, "none"), type.get("soft"));
        assertEquals(new Limits(2, 10, "none"), type.get("good"));
        assertEquals(List.of("soft"), new ArrayList<>(type.problems().keySet()));
        assertEquals(1, type.problems().get("soft").size());
        assertTrue(type.problems().get("soft").get(0).startsWith("min: "), type.problems().get("soft").get(0));
        type.load(Map.of("good", json("{}")));
        assertTrue(type.problems().isEmpty());
    }

    @Test
    void aBadFieldOnAClassEntryIsSoftToo() {
        DataEntryType<Settings> type = system.register(new DataEntryType<>("test:settings_soft", Settings.class));
        assertTrue(type.load(Map.of("a", json("{'level': 'high'}"))).isEmpty());
        assertEquals(3, type.get("a").level);
        assertTrue(type.problems().get("a").get(0).startsWith("level: "));
    }

    @Test
    void anEntryThatIsNotAnObjectFails() {
        DataEntryType<Limits> type = system.register(new DataEntryType<>("test:hard", Limits.class));
        Map<String, Exception> errors = type.load(Map.of("a", json("[1]"), "b", json("{}")));
        assertEquals(List.of("a"), new ArrayList<>(errors.keySet()));
        assertEquals(List.of("b"), new ArrayList<>(type.entries().stream().map(DataEntry::id).toList()));
    }

    @Test
    void entriesAreSortedById() {
        DataEntryType<Limits> type = system.register(new DataEntryType<>("test:sorted", Limits.class));
        Map<String, DataNode> files = new LinkedHashMap<>();
        for (String id : List.of("m:c", "a:z", "m:a", "b:b")) {
            files.put(id, json("{}"));
        }
        type.load(files);
        assertEquals(List.of("a:z", "b:b", "m:a", "m:c"), type.entries().stream().map(DataEntry::id).toList());
    }

    @Test
    void aThrowingListenerDoesNotStopTheOthers() {
        DataEntryType<Limits> type = system.register(new DataEntryType<>("test:listeners", Limits.class));
        List<String> calls = new ArrayList<>();
        type.onReload(() -> calls.add("first"));
        type.onReload(() -> {
            throw new IllegalStateException("boom");
        });
        type.onReload(() -> calls.add("third"));
        Map<String, Exception> errors = type.load(Map.of("a", json("{}")));
        assertEquals(List.of("first", "third"), calls);
        assertEquals(List.of("<onReload>"), new ArrayList<>(errors.keySet()));
        assertEquals("boom", errors.get("<onReload>").getMessage());
        assertEquals(1, type.entries().size());
    }

    @Test
    void kitchenSink() {
        DataEntryType<Rule> type = system.register(new DataEntryType<>("test:rules", Rule.class));
        DataEntry<Rule> entry = type.parse("rule", json("""
                {
                  'mode': 'beta-two',
                  'deaths': '3..',
                  'chance': '25%',
                  'tint': 'light_blue',
                  'cooldown': '1m30s',
                  'words': 'single',
                  'lines': {'hello': 3, 'bye': 1},
                  'pair': {'item': 'stone', 'count': 4},
                  'extra': {'range': [1, 2]},
                  'unknown_key': true
                }"""));
        Rule rule = entry.value();
        assertEquals(Mode.BETA_TWO, rule.mode());
        assertEquals(IntRange.atLeast(3), rule.deaths());
        assertEquals(new Chance(0.25), rule.chance());
        assertEquals(new Color(0xFF3AB3DA), rule.tint());
        assertEquals(new Ticks(1800), rule.cooldown());
        assertEquals(List.of("single"), rule.words());
        assertEquals(List.of(new WeightedList.Entry<>("hello", 3), new WeightedList.Entry<>("bye", 1)), rule.lines().entries());
        assertEquals(new Pair<>("stone", 4), rule.pair());
        assertEquals(Optional.empty(), rule.note());
        assertEquals(new IntRange(1, 2), rule.extra().get("range", IntRange.class));
        assertTrue(type.problems().isEmpty());
        DataNode written = type.write(rule);
        assertEquals(rule, type.parse("again", written).value());
    }

    @Test
    void kitchenSinkWithAllMissingStillLoads() {
        DataEntryType<Rule> type = system.register(new DataEntryType<>("test:rules_empty", Rule.class));
        Rule rule = type.parse("rule", json("{}")).value();
        assertEquals(List.of(), rule.words());
        assertEquals(WeightedList.empty(), rule.lines());
        assertEquals(DataObject.EMPTY, rule.extra());
        assertEquals(Optional.empty(), rule.note());
    }
}
