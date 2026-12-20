package xyz.volcanobay.empiric.core.sound.node;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.sound.SoundDefinition;
import xyz.volcanobay.empiric.core.sound.SoundEngine;
import xyz.volcanobay.empiric.core.sound.SoundFormat;
import xyz.volcanobay.empiric.core.sound.SoundNodeRegistry;
import xyz.volcanobay.empiric.core.sound.SoundVoice;

import static org.junit.jupiter.api.Assertions.assertTrue;

class StringNodesTest {

    private static final int SECOND = SoundFormat.SAMPLE_RATE;

    private static SoundDefinition string(double frequency) {
        return string(frequency, 0);
    }

    private static SoundDefinition string(double frequency, double stiffness) {
        return SoundDefinition.builder()
                .input("force", 0, 1, 0.5)
                .node("s", "empiric:bowed_string", n -> n.set("frequency", frequency).set("speed", 0.7).set("force", "$force").set("decay", 0.5)
                        .set("stiffness", stiffness).set("roughness", stiffness))
                .output("s").build(SoundNodeRegistry.withBuiltins());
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
    void aBowedStringPlaysInTuneAcrossAViolinsRange() {
        for (double stiffness : new double[]{0, 0.3}) {
            for (double frequency : new double[]{196, 440, 987.77, 1568}) {
                SoundEngine engine = new SoundEngine();
                engine.play(string(frequency, stiffness), 1, 0);
                float[] out = engine.renderOffline(SECOND);
                double cents = 1200 * Math.log(pitch(out, SECOND / 2, SECOND * 5 / 6, frequency) / frequency) / Math.log(2);
                String label = frequency + " Hz at stiffness " + stiffness;
                assertTrue(Math.abs(cents) < 6, label + " played " + cents + " cents out");
                assertTrue(rms(out, SECOND / 2, SECOND) > 0.05, label + " didn't keep sounding");
            }
        }
    }

    @Test
    void liftingTheBowLetsTheStringRingThenFallSilent() {
        SoundEngine engine = new SoundEngine();
        SoundVoice voice = engine.play(string(440), 1, 0);
        engine.set(voice, "force", 0, SECOND / 2);
        float[] out = engine.renderOffline(SECOND * 2);
        double bowed = rms(out, SECOND / 4, SECOND / 2);
        double ringing = rms(out, SECOND / 2, SECOND / 2 + SECOND / 20);
        double late = rms(out, SECOND * 3 / 2, SECOND * 2);
        assertTrue(ringing > bowed * 0.3, "the string stopped as soon as the bow lifted");
        assertTrue(late < bowed * 1e-3, "the string kept ringing a second after the bow lifted");
    }
}
