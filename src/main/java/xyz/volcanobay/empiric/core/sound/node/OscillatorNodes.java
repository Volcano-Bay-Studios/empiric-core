package xyz.volcanobay.empiric.core.sound.node;

import xyz.volcanobay.empiric.core.sound.SoundFormat;
import xyz.volcanobay.empiric.core.sound.SoundNode;
import xyz.volcanobay.empiric.core.sound.SoundNodeRegistry;
import xyz.volcanobay.empiric.core.sound.SoundNodeType;

final class OscillatorNodes {

    private OscillatorNodes() {
    }

    static void register(SoundNodeRegistry registry) {
        registry.register(SoundNodeType.of("empiric:sine", (params, random) -> new SineNode()).input("frequency", 440).input("amplitude", 1));
        registry.register(SoundNodeType.of("empiric:saw", (params, random) -> new SawNode()).input("frequency", 440).input("amplitude", 1));
        registry.register(SoundNodeType.of("empiric:square", (params, random) -> new SquareNode()).input("frequency", 440).input("amplitude", 1));
        registry.register(SoundNodeType.of("empiric:fm", (params, random) -> new FmNode()).input("frequency", 440).input("ratio", 1).input("index", 1).input("amplitude", 1));
    }

    private static double increment(float frequency) {
        return Math.max(0, Math.min(SoundMath.NYQUIST, frequency)) / (double) SoundFormat.SAMPLE_RATE;
    }

    private static double advance(double phase, double increment) {
        double next = phase + increment;
        return next >= 1 ? next - 1 : next;
    }

    private static float polyBlep(double phase, double increment) {
        if (phase < increment) {
            double t = phase / increment;
            return (float) (t + t - t * t - 1);
        }
        if (phase > 1 - increment) {
            double t = (phase - 1) / increment;
            return (float) (t * t + t + t + 1);
        }
        return 0;
    }

    private static final class SineNode extends SoundNode {

        private double phase;

        @Override
        public void process(float[][] in, float[][] out, int count) {
            for (int i = 0; i < count; i++) {
                out[0][i] = SoundMath.sine(phase) * in[1][i];
                phase = advance(phase, increment(in[0][i]));
            }
        }
    }

    private static final class SawNode extends SoundNode {

        private double phase;

        @Override
        public void process(float[][] in, float[][] out, int count) {
            for (int i = 0; i < count; i++) {
                double increment = increment(in[0][i]);
                out[0][i] = ((float) (2 * phase - 1) - polyBlep(phase, increment)) * in[1][i];
                phase = advance(phase, increment);
            }
        }
    }

    private static final class SquareNode extends SoundNode {

        private double phase;

        @Override
        public void process(float[][] in, float[][] out, int count) {
            for (int i = 0; i < count; i++) {
                double increment = increment(in[0][i]);
                float value = phase < 0.5 ? 1 : -1;
                value += polyBlep(phase, increment);
                value -= polyBlep(advance(phase, 0.5), increment);
                out[0][i] = value * in[1][i];
                phase = advance(phase, increment);
            }
        }
    }

    private static final class FmNode extends SoundNode {

        private double carrier;
        private double modulator;

        @Override
        public void process(float[][] in, float[][] out, int count) {
            for (int i = 0; i < count; i++) {
                double offset = in[2][i] * SoundMath.sine(modulator) / (2 * Math.PI);
                out[0][i] = SoundMath.sine(carrier + offset) * in[3][i];
                carrier = advance(carrier, increment(in[0][i]));
                modulator = advance(modulator, increment(in[0][i] * in[1][i]));
            }
        }
    }
}
