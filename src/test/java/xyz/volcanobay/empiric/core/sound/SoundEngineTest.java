package xyz.volcanobay.empiric.core.sound;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.data.DataException;
import xyz.volcanobay.empiric.core.data.TestJson;
import xyz.volcanobay.empiric.core.entry.DataEntrySystem;

import java.lang.management.ManagementFactory;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SoundEngineTest {

    private static final long THUD_HASH = -6598845143572051684L;
    private static final String THUD_JSON = """
            {
              "inputs": {
                "mass": {"min": 0.1, "max": 10, "default": 1, "unit": "kg", "smoothing": 0.01},
                "force": {"min": 0, "max": 1, "default": 0.5, "unit": "", "smoothing": 0.01}
              },
              "nodes": {
                "burst": {"type": "empiric:envelope", "points": [[0.001, 1], [0.004, 0]]},
                "noise": {"type": "empiric:white_noise", "amplitude": "burst"},
                "hit": {"type": "empiric:multiply", "a": "noise", "b": "$force"},
                "pitch": {"type": "empiric:map", "in": "$mass", "in_min": 0.1, "in_max": 10, "out_min": 2, "out_max": 0.4},
                "body": {"type": "empiric:modal", "in": "hit", "pitch": "pitch", "modes": [
                  {"frequency": 180, "decay": 0.4, "gain": 1},
                  {"frequency": 470, "decay": 0.2, "gain": 0.5},
                  {"frequency": 1130, "decay": 0.08, "gain": 0.25}
                ]}
              },
              "output": "body",
              "tail": 0.5
            }
            """;

    private final SoundNodeRegistry nodes = SoundNodeRegistry.withBuiltins();

    private SoundDefinition thud() {
        return SoundDefinition.compile(TestJson.read(TestJson.specs(), SoundGraph.class, THUD_JSON), nodes);
    }

    private SoundDefinition thudFromBuilder() {
        return SoundDefinition.builder()
                .input("mass", 0.1, 10, 1, "kg", 0.01)
                .input("force", 0, 1, 0.5, "", 0.01)
                .node("burst", "empiric:envelope", node -> node.set("points", TestJson.parse("[[0.001, 1], [0.004, 0]]")))
                .node("noise", "empiric:white_noise", node -> node.set("amplitude", "burst"))
                .node("hit", "empiric:multiply", node -> node.set("a", "noise").set("b", "$force"))
                .node("pitch", "empiric:map", node -> node.set("in", "$mass").set("in_min", 0.1).set("in_max", 10).set("out_min", 2).set("out_max", 0.4))
                .node("body", "empiric:modal", node -> node.set("in", "hit").set("pitch", "pitch").set("modes", TestJson.parse("""
                        [{"frequency": 180, "decay": 0.4, "gain": 1},
                         {"frequency": 470, "decay": 0.2, "gain": 0.5},
                         {"frequency": 1130, "decay": 0.08, "gain": 0.25}]
                        """)))
                .output("body")
                .tail(0.5)
                .build(nodes);
    }

    private SoundDefinition wind() {
        return SoundDefinition.builder()
                .input("velocity", 0, 1, 0.2, "", 0.02)
                .node("noise", "empiric:pink_noise")
                .node("centre", "empiric:map", node -> node.set("in", "$velocity").set("out_min", 200).set("out_max", 4000))
                .node("band", "empiric:svf", node -> node.set("in", "noise").set("frequency", "centre").set("q", 2))
                .node("shaped", "empiric:waveshaper", node -> node.set("in", "band.band").set("drive", 2))
                .node("echo", "empiric:comb", node -> node.set("in", "shaped").set("time", 0.031).set("feedback", 0.4).set("max_time", 0.1))
                .node("mix", "empiric:add", node -> node.set("a", "shaped").set("b", "echo"))
                .output("mix")
                .build(nodes);
    }

    private static float[] renderScene(SoundDefinition thud, SoundDefinition wind, int total, int chunk) {
        SoundEngine engine = new SoundEngine();
        SoundVoice ambience = engine.play(wind, 7, 0);
        engine.set(ambience, "velocity", 0.9f, 3333);
        engine.set(ambience, "velocity", 0.1f, 9001);
        engine.stop(ambience, 15000);
        SoundVoice hit = engine.play(thud, 42, 1234);
        engine.set(hit, "force", 1, 1234);
        engine.set(hit, "mass", 4, 2000);
        float[] out = new float[total];
        for (int offset = 0; offset < total; offset += chunk) {
            engine.render(out, offset, Math.min(chunk, total - offset));
        }
        return out;
    }

    private static long hash(float[] samples) {
        long hash = 0xCBF29CE484222325L;
        for (float sample : samples) {
            hash = (hash ^ Float.floatToRawIntBits(sample)) * 0x100000001B3L;
        }
        return hash;
    }

    private SoundDefinition enveloped(double sustain) {
        String json = """
                {
                  "nodes": {
                    "env": {"type": "empiric:adsr", "attack": 0.001, "decay": 0.05, "sustain": %s, "release": 0.05},
                    "tone": {"type": "empiric:sine", "frequency": 440, "amplitude": "env"}
                  },
                  "output": "tone",
                  "tail": 0.1
                }
                """.formatted(sustain);
        return SoundDefinition.compile(TestJson.read(TestJson.specs(), SoundGraph.class, json), nodes);
    }

    @Test
    void decayToSilenceEndsAtTheTail() {
        SoundEngine engine = new SoundEngine();
        SoundVoice voice = engine.play(enveloped(0), 1, 0);
        engine.renderOffline(SoundFormat.SAMPLE_RATE / 10);
        assertFalse(voice.isFinished(), "ended before its tail");
        engine.renderOffline(SoundFormat.SAMPLE_RATE / 10);
        assertTrue(voice.isFinished(), "kept running past its tail");
    }

    @Test
    void heldNoteEndsAtTheTailAfterRelease() {
        SoundEngine engine = new SoundEngine();
        SoundVoice voice = engine.play(enveloped(0.5), 1, 0);
        engine.renderOffline(SoundFormat.SAMPLE_RATE);
        assertFalse(voice.isFinished(), "a held note ended by itself");
        engine.stop(voice, engine.position());
        engine.renderOffline(SoundFormat.SAMPLE_RATE / 5);
        assertTrue(voice.isFinished(), "a released note kept running past its tail");
    }

    @Test
    void sameInputsGiveIdenticalOutput() {
        float[] first = renderScene(thud(), wind(), 24000, 512);
        float[] second = renderScene(thud(), wind(), 24000, 512);
        assertEquals(hash(first), hash(second));
        assertTrue(peak(first) > 0.01f);
    }

    @Test
    void outputMatchesStoredHash() {
        SoundEngine engine = new SoundEngine();
        engine.play(thud(), 12345, 0);
        assertEquals(THUD_HASH, hash(engine.renderOffline(24000)));
    }

    @Test
    void blockSizeDoesNotChangeOutput() {
        long expected = hash(renderScene(thud(), wind(), 24000, 512));
        for (int chunk : new int[]{1, 7, 64, 511, 513, 1000, 24000}) {
            assertEquals(expected, hash(renderScene(thud(), wind(), 24000, chunk)), "chunk " + chunk);
        }
    }

    @Test
    void seedChangesOutput() {
        SoundEngine first = new SoundEngine();
        SoundEngine second = new SoundEngine();
        first.play(thud(), 1, 0);
        second.play(thud(), 2, 0);
        assertNotEquals(hash(first.renderOffline(4800)), hash(second.renderOffline(4800)));
    }

    @Test
    void builderMatchesJson() {
        SoundEngine json = new SoundEngine();
        SoundEngine builder = new SoundEngine();
        json.play(thud(), 5, 0);
        builder.play(thudFromBuilder(), 5, 0);
        assertEquals(hash(json.renderOffline(12000)), hash(builder.renderOffline(12000)));
    }

    @Test
    void eventsApplyAtExactSample() {
        SoundDefinition level = SoundDefinition.builder()
                .input("level", 0, 1, 0.25, "", 0)
                .node("out", "empiric:multiply", node -> node.set("a", "$level"))
                .output("out")
                .build(nodes);
        SoundEngine engine = new SoundEngine();
        SoundVoice voice = engine.play(level, 0, 100);
        engine.set(voice, "level", 0.75f, 1000);
        float[] out = engine.renderOffline(1100);
        assertEquals(0, out[99]);
        assertEquals(0.25f, out[100]);
        assertEquals(0.25f, out[999]);
        assertEquals(0.75f, out[1000]);
    }

    @Test
    void smoothingReachesTargetOnTime() {
        SoundDefinition level = SoundDefinition.builder()
                .input("level", 0, 1, 0, "", 0.01)
                .node("out", "empiric:multiply", node -> node.set("a", "$level"))
                .output("out")
                .build(nodes);
        SoundEngine engine = new SoundEngine();
        SoundVoice voice = engine.play(level, 0, 0);
        engine.set(voice, "level", 1, 100);
        float[] out = engine.renderOffline(700);
        assertEquals(0, out[99]);
        assertEquals(0.5f, out[100 + 239], 0.01f);
        assertTrue(out[100 + 478] < 1);
        assertEquals(1, out[100 + 479]);
    }

    @Test
    void inputsAreClampedAndNanIsIgnored() {
        SoundEngine engine = new SoundEngine();
        SoundDefinition definition = thud();
        SoundVoice voice = engine.play(definition, 0, 0);
        int force = definition.inputIndex("force");
        engine.set(voice, force, 50, 0);
        engine.render(new float[1], 0, 1);
        assertEquals(1, voice.inputValue(force));
        engine.set(voice, force, Float.NaN, 1);
        engine.render(new float[2000], 0, 2000);
        assertEquals(1, voice.inputValue(force));
    }

    @Test
    void oneShotEndsAfterTail() {
        SoundEngine engine = new SoundEngine();
        SoundVoice voice = engine.play(thud(), 0, 0);
        engine.renderOffline(24000);
        assertFalse(voice.isFinished());
        engine.renderOffline(720);
        assertTrue(voice.isFinished());
        assertEquals(0, engine.activeVoices());
    }

    @Test
    void stopReleasesEnvelope() {
        SoundDefinition held = SoundDefinition.builder()
                .node("env", "empiric:adsr", node -> node.set("attack", 0.001).set("decay", 0.001).set("sustain", 1).set("release", 0.01))
                .node("tone", "empiric:sine", node -> node.set("amplitude", "env"))
                .output("tone")
                .build(nodes);
        SoundEngine engine = new SoundEngine();
        SoundVoice voice = engine.play(held, 0, 0);
        engine.renderOffline(4800);
        assertFalse(voice.isFinished());
        engine.stop(voice, engine.position());
        engine.renderOffline(400);
        assertFalse(voice.isFinished());
        engine.renderOffline(100);
        assertTrue(voice.isFinished());
    }

    @Test
    void stopFadesVoiceWithoutEnvelope() {
        SoundEngine engine = new SoundEngine();
        SoundVoice voice = engine.play(wind(), 0, 0);
        engine.renderOffline(1000);
        engine.stop(voice, 1000);
        float[] out = engine.renderOffline(300);
        assertTrue(voice.isFinished());
        assertEquals(0, out[240]);
    }

    @Test
    void faultyVoiceIsKilledAndOthersKeepPlaying() {
        SoundNodeRegistry registry = SoundNodeRegistry.withBuiltins();
        registry.register(SoundNodeType.of("test:nan", (params, random) -> new SoundNode() {
            private int elapsed;

            @Override
            public void process(float[][] in, float[][] out, int count) {
                for (int i = 0; i < count; i++) {
                    out[0][i] = elapsed++ < 100 ? 0.5f : Float.NaN;
                }
            }
        }));
        SoundDefinition broken = SoundDefinition.builder().node("bad", "test:nan").output("bad").build(registry);
        SoundDefinition tone = SoundDefinition.builder().node("tone", "empiric:sine").output("tone").build(registry);
        SoundEngine engine = new SoundEngine();
        SoundVoice faulty = engine.play(broken, 0, 0);
        SoundVoice healthy = engine.play(tone, 0, 0);
        float[] out = engine.renderOffline(2000);
        assertTrue(faulty.isFaulted());
        assertTrue(faulty.isFinished());
        assertFalse(healthy.isFinished());
        for (float sample : out) {
            assertTrue(Float.isFinite(sample));
        }
    }

    @Test
    void embeddedGraphsWorkAndKeepSeparateRandomness() {
        Map<String, SoundGraph> graphs = new HashMap<>();
        graphs.put("test:hiss", SoundDefinition.builder()
                .input("level", 0, 1, 0.5)
                .node("noise", "empiric:white_noise", node -> node.set("amplitude", "$level"))
                .output("noise")
                .toGraph());
        SoundDefinition definition = SoundDefinition.builder()
                .input("level", 0, 1, 0.5, "", 0)
                .graph("left", "test:hiss", node -> node.set("level", "$level"))
                .graph("right", "test:hiss", node -> node.set("level", "$level"))
                .node("difference", "empiric:map", node -> node.set("in", "left").set("out_min", 0).set("out_max", 1))
                .node("mix", "empiric:add", node -> node.set("a", "difference").set("b", "right"))
                .output("mix")
                .build(nodes, graphs::get);
        assertEquals(4, definition.nodeCount());
        SoundEngine engine = new SoundEngine();
        engine.play(definition, 9, 0);
        assertTrue(peak(engine.renderOffline(1000)) > 0);

        SoundDefinition twoHisses = SoundDefinition.builder()
                .graph("left", "test:hiss", node -> node.set("level", 1))
                .graph("right", "test:hiss", node -> node.set("level", 1))
                .node("cancel", "empiric:multiply", node -> node.set("a", "right").set("b", -1))
                .node("mix", "empiric:add", node -> node.set("a", "left").set("b", "cancel"))
                .output("mix")
                .build(nodes, graphs::get);
        SoundEngine cancelEngine = new SoundEngine();
        cancelEngine.play(twoHisses, 9, 0);
        assertTrue(peak(cancelEngine.renderOffline(1000)) > 0.01f);
    }

    @Test
    void invalidGraphsAreRejected() {
        assertThrows(DataException.class, () -> SoundDefinition.builder()
                .node("a", "empiric:add", node -> node.set("a", "b"))
                .node("b", "empiric:add", node -> node.set("a", "a"))
                .output("a")
                .build(nodes));
        assertThrows(DataException.class, () -> SoundDefinition.builder().node("a", "empiric:nope").output("a").build(nodes));
        assertThrows(DataException.class, () -> SoundDefinition.builder().node("a", "empiric:sine", node -> node.set("typo", 1)).output("a").build(nodes));
        assertThrows(DataException.class, () -> SoundDefinition.builder().node("a", "empiric:sine", node -> node.set("frequency", "$missing")).output("a").build(nodes));
        assertThrows(DataException.class, () -> SoundDefinition.builder().node("a", "empiric:svf").output("a.nope").build(nodes));
        assertThrows(DataException.class, () -> SoundDefinition.builder().node("a", "empiric:biquad", node -> node.set("mode", "nope")).output("a").build(nodes));
        assertThrows(DataException.class, () -> SoundDefinition.builder().input("gate", 0, 1, 0).node("a", "empiric:sine").output("a").build(nodes));
        Map<String, SoundGraph> graphs = new HashMap<>();
        graphs.put("test:loop", SoundDefinition.builder().graph("self", "test:loop", node -> {
        }).output("self").toGraph());
        assertThrows(DataException.class, () -> SoundDefinition.compile(graphs.get("test:loop"), nodes, graphs::get));
    }

    @Test
    void expensiveGraphsAreRejected() {
        SoundDefinition.Builder tooMany = SoundDefinition.builder().node("n0", "empiric:sine");
        for (int i = 1; i <= SoundGraphCompiler.MAX_NODES; i++) {
            String previous = "n" + (i - 1);
            tooMany.node("n" + i, "empiric:add", node -> node.set("a", previous));
        }
        tooMany.output("n" + SoundGraphCompiler.MAX_NODES);
        assertThrows(DataException.class, () -> tooMany.build(nodes));

        SoundDefinition.Builder tooMuchDelay = SoundDefinition.builder().node("d0", "empiric:delay", node -> node.set("max_time", 6));
        tooMuchDelay.node("d1", "empiric:delay", node -> node.set("in", "d0").set("max_time", 6)).output("d1");
        assertThrows(DataException.class, () -> tooMuchDelay.build(nodes));
    }

    @Test
    void definitionsLoadFromData() {
        DataEntrySystem system = new DataEntrySystem(TestJson.specs());
        SoundDefinitionType type = system.register(new SoundDefinitionType("empiric:empiric_sounds", nodes));
        Map<String, Exception> errors = type.load(Map.of(
                "test:thud", TestJson.parse(THUD_JSON),
                "test:broken", TestJson.parse("{\"nodes\": {\"a\": {\"type\": \"empiric:nope\"}}, \"output\": \"a\"}")
        ));
        assertTrue(errors.isEmpty());
        assertNotNull(type.definition("test:thud"));
        assertNull(type.definition("test:broken"));
        assertTrue(type.compileErrors().containsKey("test:broken"));
        SoundEngine loaded = new SoundEngine();
        SoundEngine direct = new SoundEngine();
        loaded.play(type.definition("test:thud"), 3, 0);
        direct.play(thud(), 3, 0);
        assertEquals(hash(direct.renderOffline(4800)), hash(loaded.renderOffline(4800)));
    }

    @Test
    void renderDoesNotAllocate() {
        com.sun.management.ThreadMXBean threads = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        SoundEngine engine = new SoundEngine();
        SoundDefinition definition = wind();
        for (int i = 0; i < 8; i++) {
            engine.play(definition, i, 0);
        }
        float[] block = new float[SoundFormat.BLOCK_SIZE];
        for (int i = 0; i < 2000; i++) {
            engine.render(block, 0, block.length);
        }
        long thread = Thread.currentThread().threadId();
        long before = threads.getThreadAllocatedBytes(thread);
        for (int i = 0; i < 200; i++) {
            engine.render(block, 0, block.length);
        }
        long allocated = threads.getThreadAllocatedBytes(thread) - before;
        assertEquals(0, allocated);
    }

    private static float peak(float[] samples) {
        float peak = 0;
        for (float sample : samples) {
            peak = Math.max(peak, Math.abs(sample));
        }
        return peak;
    }
}
