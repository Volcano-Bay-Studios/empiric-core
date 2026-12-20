package xyz.volcanobay.empiric.core.sound.node;

import xyz.volcanobay.empiric.core.sound.SoundFormat;
import xyz.volcanobay.empiric.core.sound.SoundNode;
import xyz.volcanobay.empiric.core.sound.SoundNodeRegistry;
import xyz.volcanobay.empiric.core.sound.SoundNodeType;

final class MathNodes {

    private MathNodes() {
    }

    static void register(SoundNodeRegistry registry) {
        registry.register(SoundNodeType.of("empiric:add", (params, random) -> new AddNode()).input("a", 0).input("b", 0));
        registry.register(SoundNodeType.of("empiric:multiply", (params, random) -> new MultiplyNode()).input("a", 1).input("b", 1));
        registry.register(SoundNodeType.of("empiric:map", (params, random) -> new MapNode()).input("in", 0).input("in_min", 0).input("in_max", 1).input("out_min", 0).input("out_max", 1));
        registry.register(SoundNodeType.of("empiric:clamp", (params, random) -> new ClampNode()).input("in", 0).input("min", -1).input("max", 1));
        registry.register(SoundNodeType.of("empiric:smooth", (params, random) -> new SmoothNode()).input("in", 0).input("time", 0.01f));
        registry.register(SoundNodeType.of("empiric:waveshaper", (params, random) -> new WaveshaperNode()).input("in", 0).input("drive", 1).input("mix", 1));
        registry.register(SoundNodeType.of("empiric:power", (params, random) -> new PowerNode()).input("in", 0).input("exponent", 1));
    }

    private static final class PowerNode extends SoundNode {

        private float lastIn = Float.NaN;
        private float lastExponent = Float.NaN;
        private float result;

        @Override
        public void process(float[][] in, float[][] out, int count) {
            for (int i = 0; i < count; i++) {
                float value = in[0][i];
                float exponent = in[1][i];
                if (value != lastIn || exponent != lastExponent) {
                    lastIn = value;
                    lastExponent = exponent;
                    result = value <= 0 ? 0 : (float) StrictMath.pow(value, exponent);
                }
                out[0][i] = result;
            }
        }
    }

    private static final class AddNode extends SoundNode {

        @Override
        public void process(float[][] in, float[][] out, int count) {
            for (int i = 0; i < count; i++) {
                out[0][i] = in[0][i] + in[1][i];
            }
        }
    }

    private static final class MultiplyNode extends SoundNode {

        @Override
        public void process(float[][] in, float[][] out, int count) {
            for (int i = 0; i < count; i++) {
                out[0][i] = in[0][i] * in[1][i];
            }
        }
    }

    private static final class MapNode extends SoundNode {

        @Override
        public void process(float[][] in, float[][] out, int count) {
            for (int i = 0; i < count; i++) {
                float range = in[2][i] - in[1][i];
                float amount = range == 0 ? 0 : (in[0][i] - in[1][i]) / range;
                out[0][i] = in[3][i] + (in[4][i] - in[3][i]) * amount;
            }
        }
    }

    private static final class ClampNode extends SoundNode {

        @Override
        public void process(float[][] in, float[][] out, int count) {
            for (int i = 0; i < count; i++) {
                out[0][i] = Math.max(in[1][i], Math.min(in[2][i], in[0][i]));
            }
        }
    }

    private static final class SmoothNode extends SoundNode {

        private float lastTime = Float.NaN;
        private float coefficient;
        private float value;
        private boolean started;

        @Override
        public void process(float[][] in, float[][] out, int count) {
            for (int i = 0; i < count; i++) {
                float time = in[1][i];
                if (time != lastTime) {
                    lastTime = time;
                    coefficient = time <= 0 ? 0 : (float) StrictMath.exp(-1 / (time * SoundFormat.SAMPLE_RATE));
                }
                if (!started) {
                    value = in[0][i];
                    started = true;
                }
                value = SoundMath.flush(in[0][i] + (value - in[0][i]) * coefficient);
                out[0][i] = value;
            }
        }
    }

    private static final class WaveshaperNode extends SoundNode {

        @Override
        public void process(float[][] in, float[][] out, int count) {
            for (int i = 0; i < count; i++) {
                float x = Math.max(-3, Math.min(3, in[0][i] * in[1][i]));
                float shaped = x * (27 + x * x) / (27 + 9 * x * x);
                out[0][i] = in[0][i] + (shaped - in[0][i]) * in[2][i];
            }
        }
    }
}
