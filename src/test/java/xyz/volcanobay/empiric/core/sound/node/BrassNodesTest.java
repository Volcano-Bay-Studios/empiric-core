package xyz.volcanobay.empiric.core.sound.node;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.sound.SoundDefinition;
import xyz.volcanobay.empiric.core.sound.SoundEngine;
import xyz.volcanobay.empiric.core.sound.SoundNodeRegistry;
import xyz.volcanobay.empiric.core.sound.SoundVoice;

import static org.junit.jupiter.api.Assertions.assertTrue;

class BrassNodesTest {

    private static final int SECOND = 48000;

    private static SoundDefinition tube(double frequency) {
        return SoundDefinition.builder()
                .input("pressure", 0, 1, 0.5)
                .node("b", "empiric:lip_brass", n -> n.set("frequency", frequency).set("pressure", "$pressure").set("noise", 0))
                .output("b").build(SoundNodeRegistry.withBuiltins());
    }

    private static double pitch(float[] samples, int from, int to, double expected) {
        int lowest = (int) (SECOND / (expected * 1.2));
        int highest = (int) (SECOND / (expected / 1.2)) + 2;
        double[] match = new double[highest + 2];
        for (int lag = lowest - 1; lag <= highest + 1; lag++) {
            double sum = 0;
            for (int i = from; i < to; i++) {
                sum += samples[i] * samples[i + lag];
            }
            match[lag] = sum;
        }
        int best = lowest;
        for (int lag = lowest; lag <= highest; lag++) {
            if (match[lag] > match[best]) {
                best = lag;
            }
        }
        double a = match[best - 1];
        double b = match[best];
        double c = match[best + 1];
        return SECOND / (best + 0.5 * (a - c) / (a - 2 * b + c));
    }

    private static double rms(float[] samples, int from, int to) {
        double sum = 0;
        for (int i = from; i < to; i++) {
            sum += samples[i] * samples[i];
        }
        return Math.sqrt(sum / (to - from));
    }

    @Test
    void lipsBuzzInTuneFromSoftToLoudAcrossTheRange() {
        for (double frequency : new double[]{41, 117, 233, 466, 932}) {
            for (float pressure : new float[]{0.25f, 0.5f, 1}) {
                SoundEngine engine = new SoundEngine();
                SoundVoice voice = engine.play(tube(frequency), 1, 0);
                engine.set(voice, "pressure", pressure, 0);
                float[] out = engine.renderOffline(SECOND);
                String label = frequency + " Hz at pressure " + pressure;
                assertTrue(rms(out, SECOND / 2, SECOND) > 0.01, label + " didn't buzz");
                double cents = 1200 * Math.log(pitch(out, SECOND / 2, SECOND * 3 / 4, frequency) / frequency) / Math.log(2);
                assertTrue(Math.abs(cents) < 15, label + " played " + cents + " cents out");
            }
        }
    }

    private static float[] steepened(float amount) {
        SoundEngine engine = new SoundEngine();
        engine.play(SoundDefinition.builder()
                .node("tone", "empiric:sine", n -> n.set("frequency", 500).set("amplitude", 0.2))
                .node("s", "empiric:steepen", n -> n.set("in", "tone").set("amount", amount))
                .output("s").build(SoundNodeRegistry.withBuiltins()), 1, 0);
        return engine.renderOffline(SECOND / 2);
    }

    private static double harmonic(float[] samples, double frequency) {
        double real = 0;
        double imaginary = 0;
        for (int i = SECOND / 8; i < SECOND / 8 + 4800; i++) {
            double phase = 2 * Math.PI * frequency * i / SECOND;
            real += samples[i] * Math.cos(phase);
            imaginary += samples[i] * Math.sin(phase);
        }
        return Math.hypot(real, imaginary) / 2400;
    }

    @Test
    void steepeningAddsBrightHarmonicsOnlyWhenAskedTo() {
        float[] plain = steepened(0);
        float[] blaring = steepened(1);
        assertTrue(harmonic(plain, 1500) < 1e-3, "amount 0 changed the sound");
        assertTrue(harmonic(blaring, 1500) > 0.02, "amount 1 didn't add upper harmonics");
        assertTrue(Math.abs(harmonic(blaring, 500) - harmonic(plain, 500)) < 0.05, "steepening changed the note's own level");
    }

    @Test
    void theTubeFallsSilentWhenTheBreathStops() {
        SoundEngine engine = new SoundEngine();
        SoundVoice voice = engine.play(tube(233), 1, 0);
        engine.set(voice, "pressure", 0, SECOND / 2);
        float[] out = engine.renderOffline(SECOND * 2);
        assertTrue(rms(out, SECOND / 4, SECOND / 2) > 0.01, "the tube didn't buzz while blown");
        assertTrue(rms(out, SECOND * 3 / 2, SECOND * 2) < 1e-4, "the tube kept sounding after the breath stopped");
    }
}
