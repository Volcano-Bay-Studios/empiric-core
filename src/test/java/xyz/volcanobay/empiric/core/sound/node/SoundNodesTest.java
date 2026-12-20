package xyz.volcanobay.empiric.core.sound.node;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.data.TestJson;
import xyz.volcanobay.empiric.core.sound.SoundDefinition;
import xyz.volcanobay.empiric.core.sound.SoundEngine;
import xyz.volcanobay.empiric.core.sound.SoundNode;
import xyz.volcanobay.empiric.core.sound.SoundNodeRegistry;
import xyz.volcanobay.empiric.core.sound.SoundNodeType;

import java.util.Arrays;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SoundNodesTest {

    private static final int SECOND = 48000;

    private final SoundNodeRegistry nodes = registry();

    private static SoundNodeRegistry registry() {
        SoundNodeRegistry registry = SoundNodeRegistry.withBuiltins();
        registry.register(SoundNodeType.of("test:impulse", (params, random) -> new SoundNode() {
            private boolean fired;

            @Override
            public void process(float[][] in, float[][] out, int count) {
                Arrays.fill(out[0], 0, count, 0);
                if (!fired) {
                    out[0][0] = 1;
                    fired = true;
                }
            }
        }));
        return registry;
    }

    private float[] render(SoundDefinition definition, int samples) {
        SoundEngine engine = new SoundEngine();
        engine.play(definition, 11, 0);
        return engine.renderOffline(samples);
    }

    private float[] tone(String type, double frequency) {
        return render(SoundDefinition.builder().node("osc", type, node -> node.set("frequency", frequency)).output("osc").build(nodes), SECOND);
    }

    private float[] filtered(String type, String output, double toneFrequency, Consumer<SoundDefinition.NodeBuilder> setup) {
        SoundDefinition definition = SoundDefinition.builder()
                .node("osc", "empiric:sine", node -> node.set("frequency", toneFrequency))
                .node("filter", type, node -> {
                    node.set("in", "osc");
                    setup.accept(node);
                })
                .output(output)
                .build(nodes);
        return Arrays.copyOfRange(render(definition, SECOND), SECOND / 2, SECOND);
    }

    private float[] impulseThrough(String type, int samples, Consumer<SoundDefinition.NodeBuilder> setup) {
        SoundDefinition definition = SoundDefinition.builder()
                .node("impulse", "test:impulse")
                .node("node", type, node -> {
                    node.set("in", "impulse");
                    setup.accept(node);
                })
                .output("node")
                .build(nodes);
        return render(definition, samples);
    }

    private static int risingCrossings(float[] samples) {
        int crossings = 0;
        for (int i = 1; i < samples.length; i++) {
            if (samples[i - 1] < 0 && samples[i] >= 0) {
                crossings++;
            }
        }
        return crossings;
    }

    private static double rms(float[] samples) {
        double sum = 0;
        for (float sample : samples) {
            sum += sample * sample;
        }
        return Math.sqrt(sum / samples.length);
    }

    private static double energy(float[] samples) {
        double sum = 0;
        for (float sample : samples) {
            sum += sample * sample;
        }
        return sum;
    }

    private static float peak(float[] samples, int from, int to) {
        float peak = 0;
        for (int i = from; i < to; i++) {
            peak = Math.max(peak, Math.abs(samples[i]));
        }
        return peak;
    }

    private static double correlation(float[] samples) {
        double together = 0;
        double alone = 0;
        for (int i = 1; i < samples.length; i++) {
            together += samples[i] * samples[i - 1];
            alone += samples[i] * samples[i];
        }
        return together / alone;
    }

    @Test
    void oscillatorsHitTheirFrequency() {
        for (String type : new String[]{"empiric:sine", "empiric:saw", "empiric:square", "empiric:fm"}) {
            int crossings = risingCrossings(tone(type, 1000));
            assertTrue(Math.abs(crossings - 1000) <= 1, type + " crossed " + crossings);
        }
        assertEquals(Math.sqrt(0.5), rms(tone("empiric:sine", 1000)), 0.001);
    }

    @Test
    void sineHandlesPhaseJustBelowZero() {
        assertEquals(0, SoundMath.sine(-1e-20), 1e-4);
        assertEquals(1, SoundMath.sine(0.25), 1e-4);
        assertEquals(-1, SoundMath.sine(-0.25), 1e-4);
    }

    @Test
    void biquadModesShapeTones() {
        double input = Math.sqrt(0.5);
        assertTrue(rms(filtered("empiric:biquad", "filter", 8000, node -> node.set("mode", "lowpass").set("frequency", 200))) < input * 0.01);
        assertEquals(input, rms(filtered("empiric:biquad", "filter", 50, node -> node.set("mode", "lowpass").set("frequency", 2000))), 0.01);
        assertTrue(rms(filtered("empiric:biquad", "filter", 50, node -> node.set("mode", "highpass").set("frequency", 2000))) < input * 0.01);
        assertEquals(input, rms(filtered("empiric:biquad", "filter", 1000, node -> node.set("mode", "bandpass").set("frequency", 1000).set("q", 4))), 0.01);
        assertTrue(rms(filtered("empiric:biquad", "filter", 1000, node -> node.set("mode", "notch").set("frequency", 1000).set("q", 2))) < input * 0.01);
    }

    @Test
    void stateVariableOutputsShapeTones() {
        double input = Math.sqrt(0.5);
        Consumer<SoundDefinition.NodeBuilder> setup = node -> node.set("frequency", 1000);
        assertTrue(rms(filtered("empiric:svf", "filter.low", 12000, setup)) < input * 0.1);
        assertTrue(rms(filtered("empiric:svf", "filter.high", 60, setup)) < input * 0.01);
        assertEquals(input, rms(filtered("empiric:svf", "filter.low", 60, setup)), 0.01);
        assertEquals(input, rms(filtered("empiric:svf", "filter.high", 12000, setup)), 0.02);
        assertTrue(rms(filtered("empiric:svf", "filter.notch", 1000, setup)) < input * 0.01);
    }

    @Test
    void modalRingsAtItsFrequencyAndDecaysOnTime() {
        float[] out = impulseThrough("empiric:modal", SECOND, node -> node.set("modes", TestJson.parse("[{\"frequency\": 440, \"decay\": 0.5, \"gain\": 1}]")));
        assertEquals(1, peak(out, 0, 200), 0.05);
        assertTrue(Math.abs(risingCrossings(out) - 440) <= 2);
        float atDecay = peak(out, SECOND / 2, SECOND / 2 + 200);
        assertTrue(atDecay > 0.0007f && atDecay < 0.0014f, "level at decay time " + atDecay);
    }

    @Test
    void delayArrivesOnTime() {
        float[] out = impulseThrough("empiric:delay", 400, node -> node.set("time", 100.0 / SECOND).set("max_time", 0.01));
        assertEquals(0, peak(out, 0, 100));
        assertEquals(1, out[100], 0.001);
        assertEquals(0, peak(out, 102, 400));
    }

    @Test
    void combRepeatsWithFeedback() {
        float[] out = impulseThrough("empiric:comb", 400, node -> node.set("time", 100.0 / SECOND).set("feedback", 0.5).set("max_time", 0.01));
        assertEquals(1, out[100], 0.001);
        assertEquals(0.5, out[200], 0.001);
        assertEquals(0.25, out[300], 0.001);
    }

    @Test
    void allpassKeepsEnergy() {
        float[] out = impulseThrough("empiric:allpass", SECOND / 4, node -> node.set("time", 10.0 / SECOND).set("gain", 0.5).set("max_time", 0.01));
        assertEquals(1, energy(out), 0.01);
    }

    @Test
    void noiseColoursDiffer() {
        double white = correlation(render(SoundDefinition.builder().node("n", "empiric:white_noise").output("n").build(nodes), SECOND));
        double pink = correlation(render(SoundDefinition.builder().node("n", "empiric:pink_noise").output("n").build(nodes), SECOND));
        double brown = correlation(render(SoundDefinition.builder().node("n", "empiric:brown_noise").output("n").build(nodes), SECOND));
        assertTrue(Math.abs(white) < 0.02, "white " + white);
        assertTrue(pink > 0.3 && pink < 0.95, "pink " + pink);
        assertTrue(brown > 0.95, "brown " + brown);
    }

    @Test
    void randomTriggerFiresAtItsRate() {
        float[] out = render(SoundDefinition.builder().node("t", "empiric:random_trigger", node -> node.set("rate", 100)).output("t").build(nodes), SECOND * 10);
        int fired = 0;
        for (float sample : out) {
            if (sample > 0) {
                fired++;
            }
        }
        assertTrue(fired > 850 && fired < 1150, "fired " + fired);
    }

    @Test
    void envelopeFollowsItsPoints() {
        SoundDefinition definition = SoundDefinition.builder()
                .node("env", "empiric:envelope", node -> node.set("points", TestJson.parse("[[0.01, 1], [0.01, 0.5], [0.01, 0]]")))
                .output("env")
                .tail(0.01)
                .build(nodes);
        float[] out = render(definition, 2000);
        assertEquals(0.5f, out[239], 0.01f);
        assertEquals(1, out[479], 0.001f);
        assertEquals(0.5f, out[959], 0.001f);
        assertEquals(0, out[1439], 0.001f);
    }

    @Test
    void mathNodesCompute() {
        SoundDefinition mapped = SoundDefinition.builder().node("m", "empiric:map", node -> node.set("in", 5).set("in_min", 0).set("in_max", 10).set("out_min", 100).set("out_max", 200)).node("scale", "empiric:multiply", node -> node.set("a", "m").set("b", 0.001)).output("scale").build(nodes);
        assertEquals(0.15f, render(mapped, 10)[5], 1e-5f);
        SoundDefinition clamped = SoundDefinition.builder().node("c", "empiric:clamp", node -> node.set("in", 0.9).set("max", 0.25)).output("c").build(nodes);
        assertEquals(0.25f, render(clamped, 10)[5]);
        SoundDefinition shaped = SoundDefinition.builder().node("w", "empiric:waveshaper", node -> node.set("in", 1).set("drive", 100)).output("w").build(nodes);
        assertEquals(1, render(shaped, 10)[5], 0.001f);
    }
}
