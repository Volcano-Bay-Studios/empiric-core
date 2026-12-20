package xyz.volcanobay.empiric.core.sound;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.data.TestJson;
import xyz.volcanobay.empiric.core.entry.DataEntrySystem;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SoundVoiceManagerTest {

    private static final long BLOCK_NANOS = SoundFormat.BLOCK_SIZE * 1_000_000_000L / SoundFormat.SAMPLE_RATE;

    private final SoundNodeRegistry nodes = SoundNodeRegistry.withBuiltins();
    private final SoundDefinition tone = SoundDefinition.builder()
            .input("level", 0, 1, 1, "", 0)
            .node("osc", "empiric:sine", node -> node.set("amplitude", "$level"))
            .output("osc")
            .build(nodes);
    private final SoundDefinition oneShot = SoundDefinition.builder()
            .node("env", "empiric:envelope", node -> node.set("points", TestJson.parse("[[0.05, 1], [0.05, 0]]")))
            .node("osc", "empiric:sine", node -> node.set("amplitude", "env"))
            .output("osc")
            .build(nodes);

    private static final class RecordingOutput implements SoundOutput {

        private final int channels;
        private final Set<ManagedVoice> held = new HashSet<>();
        private final Map<ManagedVoice, List<float[]>> blocks = new HashMap<>();
        private int released;

        private RecordingOutput(int channels) {
            this.channels = channels;
        }

        @Override
        public boolean acquire(ManagedVoice voice) {
            if (held.size() >= channels) {
                return false;
            }
            held.add(voice);
            return true;
        }

        @Override
        public void submit(ManagedVoice voice, float[] samples, int count) {
            assertTrue(held.contains(voice));
            blocks.computeIfAbsent(voice, key -> new ArrayList<>()).add(java.util.Arrays.copyOf(samples, count));
        }

        @Override
        public void release(ManagedVoice voice) {
            assertTrue(held.remove(voice));
            released++;
        }
    }

    private static final class NullOutput implements SoundOutput {

        @Override
        public boolean acquire(ManagedVoice voice) {
            return true;
        }

        @Override
        public void submit(ManagedVoice voice, float[] samples, int count) {
        }

        @Override
        public void release(ManagedVoice voice) {
        }
    }

    private ManagedVoice voice(SoundDefinition definition, float audibility) {
        ManagedVoice voice = new ManagedVoice(definition, 1);
        voice.setAudibility(audibility);
        return voice;
    }

    private static void run(SoundVoiceManager manager, int blocks) {
        for (int i = 0; i < blocks; i++) {
            manager.renderBlock();
        }
    }

    @Test
    void onlyLoudestVoicesRender() {
        RecordingOutput output = new RecordingOutput(4);
        SoundVoiceManager manager = new SoundVoiceManager(output, 4, () -> 0);
        List<ManagedVoice> voices = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            ManagedVoice voice = voice(tone, (i + 1) / 100f);
            voices.add(voice);
            manager.play(voice);
        }
        run(manager, 5);
        assertEquals(100, manager.voiceCount());
        assertEquals(4, manager.renderedCount());
        for (int i = 96; i < 100; i++) {
            assertTrue(output.held.contains(voices.get(i)));
        }
    }

    @Test
    void silentVoicesNeverRender() {
        RecordingOutput output = new RecordingOutput(4);
        SoundVoiceManager manager = new SoundVoiceManager(output, 4, () -> 0);
        manager.play(voice(tone, 0));
        run(manager, 3);
        assertEquals(0, manager.renderedCount());
        assertTrue(output.held.isEmpty());
    }

    @Test
    void priorityBeatsAudibility() {
        RecordingOutput output = new RecordingOutput(1);
        SoundVoiceManager manager = new SoundVoiceManager(output, 1, () -> 0);
        ManagedVoice loud = voice(tone, 1);
        ManagedVoice important = voice(tone, 0.5f);
        important.setPriority(10);
        manager.play(loud);
        manager.play(important);
        run(manager, 2);
        assertTrue(output.held.contains(important));
        assertFalse(output.held.contains(loud));
    }

    @Test
    void virtualVoiceFinishesOnTime() {
        RecordingOutput output = new RecordingOutput(1);
        SoundVoiceManager manager = new SoundVoiceManager(output, 1, () -> 0);
        manager.play(voice(tone, 1));
        ManagedVoice hidden = voice(oneShot, 0.1f);
        manager.play(hidden);
        run(manager, 9);
        assertFalse(hidden.isFinished());
        assertFalse(output.blocks.containsKey(hidden));
        run(manager, 2);
        assertTrue(hidden.isFinished());
        assertEquals(1, manager.voiceCount());
    }

    @Test
    void demotedVoiceFadesOutAndReturningVoiceFadesIn() {
        RecordingOutput output = new RecordingOutput(1);
        SoundVoiceManager manager = new SoundVoiceManager(output, 1, () -> 0);
        ManagedVoice first = voice(tone, 1);
        manager.play(first);
        run(manager, 4);
        ManagedVoice second = voice(tone, 2);
        manager.play(second);
        run(manager, 1);
        assertFalse(output.held.contains(first));
        List<float[]> firstBlocks = output.blocks.get(first);
        float[] fadeOut = firstBlocks.get(firstBlocks.size() - 1);
        assertEquals(0, fadeOut[fadeOut.length - 1], 0.01f);
        run(manager, 1);
        assertTrue(output.held.contains(second));
        float[] fadeIn = output.blocks.get(second).get(0);
        assertEquals(0, fadeIn[0], 0.01f);
    }

    @Test
    void hysteresisStopsFlapping() {
        RecordingOutput output = new RecordingOutput(1);
        SoundVoiceManager manager = new SoundVoiceManager(output, 1, () -> 0);
        ManagedVoice held = voice(tone, 1);
        manager.play(held);
        run(manager, 2);
        ManagedVoice rival = voice(tone, 1.1f);
        manager.play(rival);
        run(manager, 20);
        assertEquals(0, output.released);
        assertTrue(output.held.contains(held));
    }

    @Test
    void budgetShrinksUnderLoadAndRecovers() {
        long[] time = {0};
        long[] cost = {BLOCK_NANOS * 2};
        boolean[] started = {false};
        SoundVoiceManager manager = new SoundVoiceManager(new RecordingOutput(16), 16, () -> {
            started[0] = !started[0];
            if (!started[0]) {
                time[0] += cost[0];
            }
            return time[0];
        });
        for (int i = 0; i < 40; i++) {
            manager.play(voice(tone, 1));
        }
        run(manager, 100);
        assertEquals(SoundVoiceManager.MIN_BUDGET, manager.budget());
        assertEquals(SoundVoiceManager.MIN_BUDGET, manager.renderedCount());
        assertEquals(40, manager.voiceCount());
        cost[0] = BLOCK_NANOS / 10;
        run(manager, 400);
        assertEquals(16, manager.budget());
        assertEquals(16, manager.renderedCount());
    }

    @Test
    void aReleaseBeforeTheStartIsAppliedKeepsTheNoteShort() {
        SoundVoiceManager manager = new SoundVoiceManager(new RecordingOutput(4), 4, () -> 0);
        ManagedVoice voice = voice(tone, 1);
        manager.playAt(voice, 48000);
        manager.releaseAt(voice, 48512);
        run(manager, 98);
        assertTrue(voice.isFinished(), "the note held on past its release");
    }

    @Test
    void stopAllEndsEverything() {
        RecordingOutput output = new RecordingOutput(4);
        SoundVoiceManager manager = new SoundVoiceManager(output, 4, () -> 0);
        List<ManagedVoice> voices = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            ManagedVoice voice = voice(tone, 1);
            voices.add(voice);
            manager.play(voice);
        }
        run(manager, 2);
        manager.stopAll();
        run(manager, 1);
        assertEquals(0, manager.voiceCount());
        assertTrue(output.held.isEmpty());
        for (ManagedVoice voice : voices) {
            assertTrue(voice.isFinished());
        }
    }

    @Test
    void stopReleasesThroughEnvelope() {
        SoundDefinition held = SoundDefinition.builder()
                .node("env", "empiric:adsr", node -> node.set("sustain", 1).set("release", 0.02))
                .node("osc", "empiric:sine", node -> node.set("amplitude", "env"))
                .output("osc")
                .build(nodes);
        SoundVoiceManager manager = new SoundVoiceManager(new RecordingOutput(1), 1, () -> 0);
        ManagedVoice voice = voice(held, 1);
        manager.play(voice);
        run(manager, 20);
        assertFalse(voice.isFinished());
        manager.stop(voice);
        run(manager, 3);
        assertTrue(voice.isFinished());
    }

    @Test
    void resetOutputKeepsVoicesAndReacquires() {
        RecordingOutput output = new RecordingOutput(2);
        SoundVoiceManager manager = new SoundVoiceManager(output, 2, () -> 0);
        ManagedVoice voice = voice(tone, 1);
        manager.play(voice);
        run(manager, 2);
        output.held.clear();
        manager.resetOutput();
        assertEquals(1, manager.voiceCount());
        run(manager, 1);
        assertTrue(output.held.contains(voice));
    }

    @Test
    void manyVoicesGrowSafelyFromAnotherThread() throws InterruptedException {
        SoundVoiceManager manager = new SoundVoiceManager(new NullOutput(), 8, () -> 0);
        Thread producer = new Thread(() -> {
            for (int i = 0; i < 1500; i++) {
                manager.play(voice(oneShot, i));
            }
        });
        producer.start();
        while (producer.isAlive()) {
            manager.renderBlock();
        }
        producer.join();
        run(manager, 20);
        assertEquals(0, manager.voiceCount());
    }

    @Test
    void renderBlockDoesNotAllocate() {
        com.sun.management.ThreadMXBean threads = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        SoundVoiceManager manager = new SoundVoiceManager(new NullOutput(), 8, () -> 0);
        for (int i = 0; i < 64; i++) {
            manager.play(voice(tone, (i + 1) / 64f));
        }
        run(manager, 3000);
        long thread = Thread.currentThread().threadId();
        long before = threads.getThreadAllocatedBytes(thread);
        run(manager, 200);
        assertEquals(0, threads.getThreadAllocatedBytes(thread) - before);
    }

    @Test
    void dataOverridesResourcePack() {
        DataEntrySystem system = new DataEntrySystem(TestJson.specs());
        SoundDefinitionType type = system.register(new SoundDefinitionType("empiric:empiric_sounds", nodes));
        String quiet = "{\"nodes\": {\"a\": {\"type\": \"empiric:sine\", \"amplitude\": 0.1}}, \"output\": \"a\"}";
        String loud = "{\"nodes\": {\"a\": {\"type\": \"empiric:sine\", \"amplitude\": 0.9}, \"b\": {\"type\": \"empiric:add\", \"a\": \"a\"}}, \"output\": \"b\"}";
        type.loadResources(Map.of("test:shared", TestJson.parse(quiet), "test:pack_only", TestJson.parse(quiet)));
        assertEquals(1, type.definition("test:shared").nodeCount());
        type.load(Map.of("test:shared", TestJson.parse(loud)));
        assertEquals(2, type.definition("test:shared").nodeCount());
        assertNotNull(type.definition("test:pack_only"));
        type.load(Map.of());
        assertEquals(1, type.definition("test:shared").nodeCount());
        assertNotNull(type.write(type.defaultValue()));
    }
}
