package xyz.volcanobay.empiric.core.data.value;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.data.DataException;
import xyz.volcanobay.empiric.core.data.SpecRegistry;
import xyz.volcanobay.empiric.core.data.TestJson;
import xyz.volcanobay.empiric.core.data.tree.DataNode;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class ValueTypesTest {

    enum Fruit {
        APPLE,
        PEAR
    }

    record Item(String item, int count) {
    }

    record Rolls(WeightedList<String> names, WeightedList<Item> items, WeightedList<Fruit> fruits) {
    }

    private final SpecRegistry registry = TestJson.specs();

    private <T> T read(Class<T> type, String json) {
        return TestJson.read(registry, type, json);
    }

    private <T> T roundTrip(Class<T> type, T value) {
        assertEquals(value, TestJson.packedRoundTrip(registry, type, value));
        T structured = TestJson.read(registry, type, TestJson.write(registry, type, value));
        assertEquals(value, structured);
        return structured;
    }

    @Test
    void intRangeForms() {
        assertEquals(IntRange.exactly(5), read(IntRange.class, "5"));
        assertEquals(new IntRange(1, 5), read(IntRange.class, "[1, 5]"));
        assertEquals(new IntRange(1, 5), read(IntRange.class, "{'min': 1, 'max': 5}"));
        assertEquals(IntRange.atLeast(2), read(IntRange.class, "{'min': 2}"));
        assertEquals(IntRange.atMost(2), read(IntRange.class, "{'max': 2}"));
        assertEquals(new IntRange(1, 5), read(IntRange.class, "'1..5'"));
        assertEquals(IntRange.atLeast(3), read(IntRange.class, "'3..'"));
        assertEquals(IntRange.atMost(5), read(IntRange.class, "'..5'"));
        assertEquals(new IntRange(-5, -1), read(IntRange.class, "'-5..-1'"));
        assertEquals(IntRange.ANY, read(IntRange.class, "'*'"));
        assertEquals(IntRange.ANY, read(IntRange.class, "'any'"));
        assertEquals(IntRange.ANY, read(IntRange.class, "{}"));
        assertEquals(IntRange.exactly(4), read(IntRange.class, "'4'"));
    }

    @Test
    void intRangeRejectsBadInput() {
        assertThrows(DataException.class, () -> read(IntRange.class, "'5..1'"));
        assertThrows(DataException.class, () -> read(IntRange.class, "'abc'"));
        assertThrows(DataException.class, () -> read(IntRange.class, "[1, 2, 3]"));
        assertThrows(DataException.class, () -> read(IntRange.class, "true"));
        assertThrows(DataException.class, () -> read(IntRange.class, "1.5"));
    }

    @Test
    void intRangeMethods() {
        IntRange range = new IntRange(2, 4);
        assertTrue(range.contains(2) && range.contains(4) && !range.contains(5));
        assertEquals(4, range.clamp(10));
        assertEquals(2, range.clamp(-3));
        assertTrue(IntRange.ANY.isAny());
        assertFalse(range.isAny());
        Random random = new Random(1);
        boolean sawMin = false;
        boolean sawMax = false;
        for (int i = 0; i < 200; i++) {
            int value = range.random(random);
            assertTrue(range.contains(value));
            sawMin |= value == 2;
            sawMax |= value == 4;
        }
        assertTrue(sawMin && sawMax);
        IntRange.ANY.random(random);
        assertEquals(3, IntRange.exactly(3).random(random));
    }

    @Test
    void intRangeWritesAndPacks() {
        assertEquals(DataNode.of(5L), TestJson.write(registry, IntRange.class, IntRange.exactly(5)));
        assertEquals(TestJson.parse("{'min': 1, 'max': 5}"), TestJson.write(registry, IntRange.class, new IntRange(1, 5)));
        assertEquals(TestJson.parse("{'min': 3}"), TestJson.write(registry, IntRange.class, IntRange.atLeast(3)));
        assertEquals(TestJson.parse("{}"), TestJson.write(registry, IntRange.class, IntRange.ANY));
        for (IntRange range : List.of(IntRange.ANY, IntRange.exactly(7), new IntRange(-3, 9), IntRange.atLeast(4), IntRange.atMost(-2))) {
            roundTrip(IntRange.class, range);
        }
    }

    @Test
    void doubleRangeForms() {
        assertEquals(DoubleRange.exactly(1.5), read(DoubleRange.class, "1.5"));
        assertEquals(new DoubleRange(1, 5.5), read(DoubleRange.class, "[1, 5.5]"));
        assertEquals(new DoubleRange(0.5, 2), read(DoubleRange.class, "{'min': 0.5, 'max': 2}"));
        assertEquals(DoubleRange.atLeast(0.5), read(DoubleRange.class, "{'min': 0.5}"));
        assertEquals(new DoubleRange(1.5, 2.5), read(DoubleRange.class, "'1.5..2.5'"));
        assertEquals(DoubleRange.atLeast(3.5), read(DoubleRange.class, "'3.5..'"));
        assertEquals(DoubleRange.atMost(5), read(DoubleRange.class, "'..5'"));
        assertEquals(DoubleRange.ANY, read(DoubleRange.class, "'*'"));
        assertEquals(DoubleRange.ANY, read(DoubleRange.class, "'any'"));
        assertThrows(DataException.class, () -> read(DoubleRange.class, "'5..1'"));
        assertThrows(DataException.class, () -> read(DoubleRange.class, "'x..1'"));
    }

    @Test
    void doubleRangeMethodsAndRoundTrip() {
        DoubleRange range = new DoubleRange(1, 2);
        assertTrue(range.contains(1.5) && !range.contains(2.5));
        assertEquals(2, range.clamp(9));
        assertTrue(DoubleRange.ANY.isAny());
        Random random = new Random(2);
        for (int i = 0; i < 50; i++) {
            assertTrue(range.contains(range.random(random)));
        }
        assertThrows(IllegalStateException.class, () -> DoubleRange.ANY.random(random));
        for (DoubleRange each : List.of(DoubleRange.ANY, DoubleRange.exactly(0.25), new DoubleRange(-1.5, 3), DoubleRange.atLeast(2.5), DoubleRange.atMost(-0.5))) {
            roundTrip(DoubleRange.class, each);
        }
    }

    @Test
    void chanceForms() {
        assertEquals(new Chance(0.25), read(Chance.class, "0.25"));
        assertEquals(new Chance(0.25), read(Chance.class, "'25%'"));
        assertEquals(new Chance(0.25), read(Chance.class, "'1/4'"));
        assertEquals(new Chance(0.25), read(Chance.class, "'0.25'"));
        assertEquals(Chance.ALWAYS, read(Chance.class, "true"));
        assertEquals(Chance.NEVER, read(Chance.class, "false"));
        assertEquals(Chance.ALWAYS, read(Chance.class, "1"));
        assertEquals(Chance.NEVER, read(Chance.class, "0"));
    }

    @Test
    void chanceRejectsBadInput() {
        assertThrows(DataException.class, () -> read(Chance.class, "1.5"));
        assertThrows(DataException.class, () -> read(Chance.class, "'150%'"));
        assertThrows(DataException.class, () -> read(Chance.class, "'1/0'"));
        assertThrows(DataException.class, () -> read(Chance.class, "'often'"));
        assertThrows(DataException.class, () -> read(Chance.class, "[1]"));
    }

    @Test
    void chanceTestsAndRoundTrips() {
        Random random = new Random(3);
        for (int i = 0; i < 100; i++) {
            assertTrue(Chance.ALWAYS.test(random));
            assertFalse(Chance.NEVER.test(random));
        }
        int hits = 0;
        for (int i = 0; i < 2000; i++) {
            if (new Chance(0.5).test(random)) {
                hits++;
            }
        }
        assertTrue(hits > 800 && hits < 1200);
        assertEquals(DataNode.of(0.25), TestJson.write(registry, Chance.class, new Chance(0.25)));
        roundTrip(Chance.class, new Chance(0.125));
    }

    @Test
    void colorForms() {
        assertEquals(0xFFFF8000, read(Color.class, "'#FF8000'").argb());
        assertEquals(0x80FF8000, read(Color.class, "'#80FF8000'").argb());
        assertEquals(0xFFFF8800, read(Color.class, "'#F80'").argb());
        assertEquals(0x80FF8000, read(Color.class, "'0x80FF8000'").argb());
        assertEquals(0xFFFF8000, read(Color.class, "'0xFF8000'").argb());
        assertEquals(0xFFFF8000, read(Color.class, "16744448").argb());
        assertEquals(0x80FF8000, read(Color.class, Long.toString(0x80FF8000L)).argb());
        assertEquals(0xFFFF8000, read(Color.class, "[255, 128, 0]").argb());
        assertEquals(0x80FF8000, read(Color.class, "[255, 128, 0, 128]").argb());
        assertEquals(0xFFFF0000, read(Color.class, "[1.0, 0.0, 0.0]").argb());
        assertEquals(0x80FF0000, read(Color.class, "[1.0, 0, 0, 0.5]").argb());
        assertEquals(0xFFFF8000, read(Color.class, "{'r': 255, 'g': 128, 'b': 0}").argb());
        assertEquals(0x80FF8000, read(Color.class, "{'r': 255, 'g': 128, 'b': 0, 'a': 128}").argb());
        assertEquals(0xFFFF0000, read(Color.class, "{'r': 1.0, 'g': 0.0, 'b': 0.0}").argb());
    }

    private static final class Lazy extends Number {

        private final String text;

        Lazy(String text) {
            this.text = text;
        }

        @Override
        public int intValue() {
            return (int) doubleValue();
        }

        @Override
        public long longValue() {
            return (long) doubleValue();
        }

        @Override
        public float floatValue() {
            return (float) doubleValue();
        }

        @Override
        public double doubleValue() {
            return Double.parseDouble(text);
        }

        @Override
        public String toString() {
            return text;
        }
    }

    @Test
    void colorChannelsFromLazilyParsedNumbers() {
        DataNode ints = DataNode.array(List.of(DataNode.of(new Lazy("255")), DataNode.of(new Lazy("128")), DataNode.of(new Lazy("0"))));
        assertEquals(0xFFFF8000, TestJson.read(registry, Color.class, ints).argb());
        DataNode fractions = DataNode.array(List.of(DataNode.of(new Lazy("1.0")), DataNode.of(new Lazy("0")), DataNode.of(new Lazy("0"))));
        assertEquals(0xFFFF0000, TestJson.read(registry, Color.class, fractions).argb());
    }

    @Test
    void colorNames() {
        assertEquals(0xFFFF0000, read(Color.class, "'red'").argb());
        assertEquals(0xFF00FFFF, read(Color.class, "'Aqua'").argb());
        assertEquals(0, read(Color.class, "'transparent'").argb());
        assertEquals(0xFF0000AA, read(Color.class, "'dark_blue'").argb());
        assertEquals(0xFFFFAA00, read(Color.class, "'gold'").argb());
        assertEquals(0xFF3AB3DA, read(Color.class, "'light_blue'").argb());
        assertEquals(0xFF3AB3DA, read(Color.class, "'light-blue'").argb());
        assertEquals(0xFF808080, read(Color.class, "'gray'").argb());
    }

    @Test
    void colorRejectsBadInput() {
        assertThrows(DataException.class, () -> read(Color.class, "'#12'"));
        assertThrows(DataException.class, () -> read(Color.class, "'#GGGGGG'"));
        assertThrows(DataException.class, () -> read(Color.class, "'chartreuse-ish'"));
        assertThrows(DataException.class, () -> read(Color.class, "[1, 2]"));
        assertThrows(DataException.class, () -> read(Color.class, "[300, 0, 0]"));
        assertThrows(DataException.class, () -> read(Color.class, "[1.5, 0.0, 0.0]"));
        assertThrows(DataException.class, () -> read(Color.class, "{'x': 1}"));
        assertThrows(DataException.class, () -> read(Color.class, "true"));
    }

    @Test
    void colorAccessorsAndRoundTrip() {
        Color color = new Color(0x80FF4020);
        assertEquals(0xFF4020, color.rgb());
        assertEquals(0x80, color.alpha());
        assertEquals(0xFF, color.red());
        assertEquals(0x40, color.green());
        assertEquals(0x20, color.blue());
        assertEquals(1f, color.redF());
        assertEquals(0x40 / 255f, color.greenF());
        assertEquals(0x20 / 255f, color.blueF());
        assertEquals(0x80 / 255f, color.alphaF());
        assertEquals(0xFFFF4020, color.withAlpha(255).argb());
        assertEquals(DataNode.of("#FF4020"), TestJson.write(registry, Color.class, new Color(0xFFFF4020)));
        assertEquals(DataNode.of("#80FF4020"), TestJson.write(registry, Color.class, color));
        roundTrip(Color.class, color);
        roundTrip(Color.class, Color.WHITE);
        roundTrip(Color.class, Color.TRANSPARENT);
    }

    @Test
    void ticksForms() {
        assertEquals(new Ticks(40), read(Ticks.class, "40"));
        assertEquals(new Ticks(40), read(Ticks.class, "'40'"));
        assertEquals(new Ticks(20), read(Ticks.class, "'20t'"));
        assertEquals(new Ticks(100), read(Ticks.class, "'5s'"));
        assertEquals(new Ticks(30), read(Ticks.class, "'1.5s'"));
        assertEquals(new Ticks(2400), read(Ticks.class, "'2m'"));
        assertEquals(new Ticks(72000), read(Ticks.class, "'1h'"));
        assertEquals(new Ticks(1800), read(Ticks.class, "'1m30s'"));
        assertEquals(new Ticks(1810), read(Ticks.class, "'1m30s10t'"));
    }

    @Test
    void ticksRejectsBadInput() {
        assertThrows(DataException.class, () -> read(Ticks.class, "'soon'"));
        assertThrows(DataException.class, () -> read(Ticks.class, "'5x'"));
        assertThrows(DataException.class, () -> read(Ticks.class, "'s5'"));
        assertThrows(DataException.class, () -> read(Ticks.class, "''"));
        assertThrows(DataException.class, () -> read(Ticks.class, "true"));
    }

    @Test
    void ticksHelpersAndRoundTrip() {
        assertEquals(20, Ticks.ofSeconds(1).ticks());
        assertEquals(2.5, new Ticks(50).seconds());
        assertEquals(new Ticks(30), Ticks.ofSeconds(1.5));
        assertEquals(DataNode.of(30L), TestJson.write(registry, Ticks.class, new Ticks(30)));
        roundTrip(Ticks.class, new Ticks(123456789012L));
    }

    @Test
    void weightedListForms() {
        WeightedList<String> list = read(Rolls.class, "{'names': [{'weight': 3, 'value': 'a'}, 'b', {'weight': 0.5, 'value': 'c'}]}").names();
        assertEquals(List.of(new WeightedList.Entry<>("a", 3), new WeightedList.Entry<>("b", 1), new WeightedList.Entry<>("c", 0.5)), list.entries());
        assertEquals(4.5, list.totalWeight());
        assertEquals(List.of(new WeightedList.Entry<>("a", 1)), read(Rolls.class, "{'names': 'a'}").names().entries());
    }

    @Test
    void weightedListObjectForm() {
        Rolls rolls = read(Rolls.class, "{'names': {'a': 3, 'b': 1}, 'fruits': {'apple': 2, 'PEAR': 1}}");
        assertEquals(List.of(new WeightedList.Entry<>("a", 3), new WeightedList.Entry<>("b", 1)), rolls.names().entries());
        assertEquals(List.of(new WeightedList.Entry<>(Fruit.APPLE, 2), new WeightedList.Entry<>(Fruit.PEAR, 1)), rolls.fruits().entries());
    }

    @Test
    void weightedListRecordElements() {
        Rolls rolls = read(Rolls.class, "{'items': [{'weight': 2, 'item': 'a', 'count': 3}, {'item': 'b', 'count': 1}, {'weight': 4, 'value': {'item': 'c', 'count': 2}}]}");
        assertEquals(List.of(new WeightedList.Entry<>(new Item("a", 3), 2), new WeightedList.Entry<>(new Item("b", 1), 1), new WeightedList.Entry<>(new Item("c", 2), 4)), rolls.items().entries());
    }

    @Test
    void weightedListRejectsBadWeights() {
        assertThrows(DataException.class, () -> read(Rolls.class, "{'names': [{'weight': -1, 'value': 'a'}]}"));
        assertThrows(DataException.class, () -> read(Rolls.class, "{'names': {'a': 'heavy'}}"));
    }

    @Test
    void weightedListPicks() {
        WeightedList<String> list = WeightedList.<String>builder().add("a", 3).add("b", 1).add("never", 0).build();
        Random random = new Random(4);
        int a = 0;
        int b = 0;
        for (int i = 0; i < 4000; i++) {
            String picked = list.pick(random);
            assertTrue(picked.equals("a") || picked.equals("b"));
            if (picked.equals("a")) {
                a++;
            } else {
                b++;
            }
        }
        assertTrue(a > 2700 && a < 3300, "a was " + a);
        assertEquals(4000, a + b);
        assertNull(WeightedList.<String>empty().pick(random));
        assertTrue(WeightedList.empty().isEmpty());
        assertEquals(List.of("x", "y"), WeightedList.of("x", "y").entries().stream().map(WeightedList.Entry::value).toList());
    }

    @Test
    void weightedListWritesAndPacks() {
        Rolls rolls = new Rolls(WeightedList.<String>builder().add("a", 3).add("b").build(), WeightedList.<Item>builder().add(new Item("x", 1), 2).add(new Item("y", 2)).build(), WeightedList.of(Fruit.PEAR));
        DataNode node = TestJson.write(registry, Rolls.class, rolls);
        assertEquals(TestJson.parse("[{'weight': 3, 'value': 'a'}, 'b']"), node.get("names"));
        assertEquals(TestJson.parse("[{'weight': 2, 'value': {'item': 'x', 'count': 1}}, {'item': 'y', 'count': 2}]"), node.get("items"));
        assertEquals(rolls, TestJson.read(registry, Rolls.class, node));
        assertEquals(rolls, TestJson.packedRoundTrip(registry, Rolls.class, rolls));
    }
}
