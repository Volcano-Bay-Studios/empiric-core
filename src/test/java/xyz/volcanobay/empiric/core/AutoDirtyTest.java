package xyz.volcanobay.empiric.core;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.EmpiricEngineTest.TestAttachment;
import xyz.volcanobay.empiric.core.EmpiricEngineTest.TestAttachmentType;
import xyz.volcanobay.empiric.core.data.Data;
import xyz.volcanobay.empiric.core.data.FieldDelta;
import xyz.volcanobay.empiric.core.data.SelfSpec;
import xyz.volcanobay.empiric.core.module.*;
import xyz.volcanobay.empiric.core.module.Module;

import java.util.*;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

class AutoDirtyTest {

    @SelfSpec
    public static final class Leaf {

        @Data
        public int amount;
    }

    @SelfSpec
        public record Middle(@Data Leaf leaf) {

    }

    @SelfSpec
    public static final class Top {

        @Data
        public Middle middle = new Middle(new Leaf());
    }

    public static final class Scalars extends Module<TestAttachment> implements SyncBehavior {

        @Data
        public int value;

        @Data(track = false)
        public int manual;

        @Data(interval = 3)
        public int slow;

        @Data
        public Top top = new Top();
    }

    public static final class Entries extends Module<TestAttachment> implements SyncBehavior {

        @Data(delta = true)
        public Map<String, Leaf> leaves = new HashMap<>();
    }

    public static final class Slow extends Module<TestAttachment> implements SyncBehavior {

        @Data
        public int value;
    }

    private record Sent(BitSet fields, List<FieldDelta> deltas) {
    }

    private final EmpiricEngine engine = new EmpiricEngine();
    private final ModuleSystem modules = engine.modules();
    private final TestAttachmentType attachmentType = modules.registerAttachment(new TestAttachmentType());

    private <M extends Module<TestAttachment>> M attach(String id, Class<M> moduleClass, Supplier<M> factory, int diffEvery) {
        ModuleType<M, TestAttachment> type = modules.register(ModuleType.builder(() -> id, moduleClass, attachmentType, factory).diffEvery(diffEvery).build());
        modules.subscribe("test", type);
        return type.attach(new TestAttachment(attachmentType));
    }

    private Sent flush(Module<?> module) {
        BitSet fields = new BitSet();
        List<FieldDelta> deltas = new ArrayList<>();
        modules.flushDirty(Side.SERVER, (dirty, due) -> {
            if (dirty == module) {
                fields.or(due);
                for (int i = due.nextSetBit(0); i >= 0; i = due.nextSetBit(i + 1)) {
                    FieldDelta delta = dirty.delta(i);
                    if (delta != null) {
                        deltas.add(delta);
                    }
                }
            }
        });
        return new Sent(fields, deltas);
    }

    private static int index(Module<?> module, String field) {
        return module.spec().syncIndex(field);
    }

    @Test
    void scalarWriteSyncsWithoutMarking() {
        Scalars module = attach("test:scalars", Scalars.class, Scalars::new, 1);
        flush(module);
        module.value = 5;
        Sent sent = flush(module);
        assertEquals(BitSet.valueOf(new long[]{1L << index(module, "value")}), sent.fields());
        assertTrue(flush(module).fields().isEmpty());
    }

    @Test
    void nestedWriteThreeLevelsDown() {
        Scalars module = attach("test:scalars", Scalars.class, Scalars::new, 1);
        flush(module);
        module.top.middle.leaf.amount = 9;
        assertTrue(flush(module).fields().get(index(module, "top")));
        assertTrue(flush(module).fields().isEmpty());
    }

    @Test
    void untrackedFieldNeedsMarking() {
        Scalars module = attach("test:scalars", Scalars.class, Scalars::new, 1);
        flush(module);
        module.manual = 3;
        assertTrue(flush(module).fields().isEmpty());
        module.markDirty("manual");
        assertTrue(flush(module).fields().get(index(module, "manual")));
    }

    @Test
    void markedFieldIsSentOnce() {
        Scalars module = attach("test:scalars", Scalars.class, Scalars::new, 1);
        flush(module);
        module.value = 2;
        module.markDirty("value");
        assertTrue(flush(module).fields().get(index(module, "value")));
        assertTrue(flush(module).fields().isEmpty());
    }

    @Test
    void intervalThrottlesSends() {
        Scalars module = attach("test:scalars", Scalars.class, Scalars::new, 1);
        flush(module);
        int sends = 0;
        for (int i = 0; i < 9; i++) {
            module.slow++;
            if (flush(module).fields().get(index(module, "slow"))) {
                sends++;
            }
        }
        assertEquals(3, sends);
    }

    @Test
    void diffEverySpreadsChecks() {
        Slow module = attach("test:slow", Slow.class, Slow::new, 4);
        for (int i = 0; i < 4; i++) {
            flush(module);
        }
        module.value = 1;
        int sends = 0;
        for (int i = 0; i < 4; i++) {
            if (!flush(module).fields().isEmpty()) {
                sends++;
            }
        }
        assertEquals(1, sends);
        assertTrue(module.type().diffs() > 0);
    }

    @Test
    void deltaEntriesAreFoundOneByOne() {
        Entries module = attach("test:entries", Entries.class, Entries::new, 1);
        Leaf kept = new Leaf();
        module.leaves.put("kept", kept);
        module.leaves.put("gone", new Leaf());
        flush(module);
        assertTrue(flush(module).fields().isEmpty());

        module.leaves.put("added", new Leaf());
        module.leaves.remove("gone");
        kept.amount = 4;
        Sent sent = flush(module);
        assertEquals(1, sent.deltas().size());
        FieldDelta delta = sent.deltas().get(0);
        assertEquals(Set.of("added", "kept"), delta.changed());
        assertEquals(Set.of("gone"), delta.removed());
        assertTrue(flush(module).fields().isEmpty());
    }

    @Test
    void replacedDeltaCollectionSendsOnlyDifferences() {
        Entries module = attach("test:entries", Entries.class, Entries::new, 1);
        module.leaves.put("a", new Leaf());
        module.leaves.put("b", new Leaf());
        flush(module);
        Map<String, Leaf> replaced = new HashMap<>();
        replaced.put("a", new Leaf());
        replaced.put("c", new Leaf());
        module.leaves = replaced;
        FieldDelta delta = flush(module).deltas().get(0);
        assertEquals(Set.of("c"), delta.changed());
        assertEquals(Set.of("b"), delta.removed());
    }

    @Test
    void manualMarkingStillWorks() {
        Entries module = attach("test:entries", Entries.class, Entries::new, 1);
        flush(module);
        module.leaves.put("x", new Leaf());
        module.markDirty("leaves", "x");
        Sent sent = flush(module);
        assertEquals(Set.of("x"), sent.deltas().get(0).changed());
        assertTrue(flush(module).fields().isEmpty());
        module.markDirty("leaves");
        Sent full = flush(module);
        assertTrue(full.fields().get(index(module, "leaves")));
        assertTrue(full.deltas().isEmpty());
        assertNull(module.delta(index(module, "leaves")));
    }

    @Test
    void intervalsHoldWithTwoFilteredFlushesPerTick() {
        Scalars module = attach("test:scalars", Scalars.class, Scalars::new, 1);
        modules.tick(Side.SERVER);
        modules.flushDirty(Side.SERVER, only -> true, (dirty, due) -> {
        });
        int sends = 0;
        for (int i = 0; i < 9; i++) {
            module.slow++;
            modules.tick(Side.SERVER);
            boolean[] sent = {false};
            modules.flushDirty(Side.SERVER, only -> only == module, (dirty, due) -> sent[0] |= due.get(index(module, "slow")));
            modules.flushDirty(Side.SERVER, only -> only != module, (dirty, due) -> {
            });
            if (sent[0]) {
                sends++;
            }
        }
        assertEquals(3, sends);
        assertEquals(10, module.type().diffs());
    }
}
