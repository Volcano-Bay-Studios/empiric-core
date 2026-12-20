package xyz.volcanobay.empiric.core.sound.node;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.sound.SoundDefinition;
import xyz.volcanobay.empiric.core.sound.SoundEngine;
import xyz.volcanobay.empiric.core.sound.SoundFormat;
import xyz.volcanobay.empiric.core.sound.SoundNodeRegistry;
import xyz.volcanobay.empiric.core.sound.SoundSamples;

import java.util.Arrays;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SampleNodesTest {

    private static float[] ramp(int length) {
        float[] samples = new float[length];
        for (int i = 0; i < length; i++) {
            samples[i] = i / (float) length;
        }
        return samples;
    }

    private static float[] render(SoundDefinition definition, long seed, int samples) {
        SoundEngine engine = new SoundEngine();
        engine.play(definition, seed, 0);
        return engine.renderOffline(samples);
    }

    @AfterEach
    void clear() {
        SoundSamples.replace(Map.of());
    }

    @Test
    void playsARecordingOnceThenGoesSilent() {
        SoundSamples.replace(Map.of("test:ramp", ramp(1000)));
        SoundDefinition definition = SoundDefinition.builder().node("s", "empiric:sample", n -> n.set("sample", "test:ramp")).output("s").build(SoundNodeRegistry.withBuiltins());
        float[] out = render(definition, 1, 2000);
        assertEquals(0.5f, out[500], 1e-4f);
        assertEquals(0, out[1500]);
    }

    @Test
    void loopsAndChangesSpeed() {
        SoundSamples.replace(Map.of("test:ramp", ramp(1000)));
        SoundDefinition definition = SoundDefinition.builder().node("s", "empiric:sample", n -> n.set("sample", "test:ramp").set("loop", 1).set("speed", 2)).output("s").build(SoundNodeRegistry.withBuiltins());
        float[] out = render(definition, 1, 1200);
        assertEquals(0.5f, out[250], 1e-4f);
        assertEquals(0.4f, out[700], 1e-4f);
    }

    @Test
    void aMissingRecordingIsSilent() {
        SoundDefinition definition = SoundDefinition.builder().node("s", "empiric:sample", n -> n.set("sample", "test:none")).output("s").build(SoundNodeRegistry.withBuiltins());
        float[] out = render(definition, 1, 1000);
        float[] silent = new float[1000];
        assertArrayEquals(silent, out);
    }

    @Test
    void granularIsDeterministicAndAudible() {
        float[] tone = new float[SoundFormat.SAMPLE_RATE];
        for (int i = 0; i < tone.length; i++) {
            tone[i] = (float) StrictMath.sin(i * 0.05);
        }
        SoundSamples.replace(Map.of("test:tone", tone));
        SoundDefinition definition = SoundDefinition.builder().node("g", "empiric:granular", n -> n.set("sample", "test:tone").set("position", 0.5)).output("g").build(SoundNodeRegistry.withBuiltins());
        float[] first = render(definition, 7, 24000);
        float[] second = render(definition, 7, 24000);
        float[] other = render(definition, 8, 24000);
        assertArrayEquals(first, second);
        assertTrue(!Arrays.equals(first, other));
        float peak = 0;
        for (float sample : first) {
            peak = Math.max(peak, Math.abs(sample));
        }
        assertTrue(peak > 0.2f);
    }

    @Test
    void convertsStereoToMonoAtTheEngineRate() {
        float[] stereo = new float[4800];
        for (int frame = 0; frame < 2400; frame++) {
            stereo[frame * 2] = 1;
            stereo[frame * 2 + 1] = 0;
        }
        float[] converted = SoundSamples.convert(stereo, 2, 24000);
        assertEquals(4799, converted.length);
        assertEquals(0.5f, converted[100], 1e-5f);
    }
}
