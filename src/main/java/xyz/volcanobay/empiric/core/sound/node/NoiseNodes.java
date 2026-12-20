package xyz.volcanobay.empiric.core.sound.node;

import xyz.volcanobay.empiric.core.sound.SoundFormat;
import xyz.volcanobay.empiric.core.sound.SoundNode;
import xyz.volcanobay.empiric.core.sound.SoundNodeRegistry;
import xyz.volcanobay.empiric.core.sound.SoundNodeType;
import xyz.volcanobay.empiric.core.sound.SoundRandom;

final class NoiseNodes {

    private NoiseNodes() {
    }

    static void register(SoundNodeRegistry registry) {
        registry.register(SoundNodeType.of("empiric:white_noise", (params, random) -> new WhiteNoiseNode(random)).input("amplitude", 1));
        registry.register(SoundNodeType.of("empiric:pink_noise", (params, random) -> new PinkNoiseNode(random)).input("amplitude", 1));
        registry.register(SoundNodeType.of("empiric:brown_noise", (params, random) -> new BrownNoiseNode(random)).input("amplitude", 1));
        registry.register(SoundNodeType.of("empiric:random_trigger", (params, random) -> new RandomTriggerNode(random)).input("rate", 10).input("amplitude", 1));
        registry.register(SoundNodeType.of("empiric:wander", (params, random) -> new WanderNode(random)).input("rate", 1).input("amount", 1));
    }

    private static final class WhiteNoiseNode extends SoundNode {

        private final SoundRandom random;

        private WhiteNoiseNode(SoundRandom random) {
            this.random = random;
        }

        @Override
        public void process(float[][] in, float[][] out, int count) {
            for (int i = 0; i < count; i++) {
                out[0][i] = random.nextBipolar() * in[0][i];
            }
        }
    }

    private static final class PinkNoiseNode extends SoundNode {

        private final SoundRandom random;
        private float b0;
        private float b1;
        private float b2;

        private PinkNoiseNode(SoundRandom random) {
            this.random = random;
        }

        @Override
        public void process(float[][] in, float[][] out, int count) {
            for (int i = 0; i < count; i++) {
                float white = random.nextBipolar();
                b0 = 0.99765f * b0 + white * 0.0990460f;
                b1 = 0.96300f * b1 + white * 0.2965164f;
                b2 = 0.57000f * b2 + white * 1.0526913f;
                out[0][i] = (b0 + b1 + b2 + white * 0.1848f) * 0.25f * in[0][i];
            }
        }
    }

    private static final class BrownNoiseNode extends SoundNode {

        private final SoundRandom random;
        private float level;

        private BrownNoiseNode(SoundRandom random) {
            this.random = random;
        }

        @Override
        public void process(float[][] in, float[][] out, int count) {
            for (int i = 0; i < count; i++) {
                level = 0.998f * level + random.nextBipolar() * 0.02f;
                out[0][i] = level * 3.5f * in[0][i];
            }
        }
    }

    private static final class RandomTriggerNode extends SoundNode {

        private final SoundRandom random;

        private RandomTriggerNode(SoundRandom random) {
            this.random = random;
        }

        @Override
        public void process(float[][] in, float[][] out, int count) {
            for (int i = 0; i < count; i++) {
                boolean fires = random.nextFloat() < in[0][i] / SoundFormat.SAMPLE_RATE;
                float strength = 0.5f + 0.5f * random.nextFloat();
                out[0][i] = fires ? strength * in[1][i] : 0;
            }
        }
    }

    /**
     * A value that drifts smoothly and unpredictably between -{@code amount} and {@code amount}, for the small
     * variations that keep a part from sounding mechanical, like a player's vibrato speeding up and slowing down.
     *
     * <p>{@code rate} is roughly how many new directions it takes per second. A rate of 0 holds one random value for
     * the whole note, which suits small per-note differences such as tuning.
     */
    private static final class WanderNode extends SoundNode {

        private final SoundRandom random;
        private float from;
        private float to;
        private double phase;

        private WanderNode(SoundRandom random) {
            this.random = random;
            from = random.nextBipolar();
            to = random.nextBipolar();
        }

        @Override
        public void process(float[][] in, float[][] out, int count) {
            for (int i = 0; i < count; i++) {
                float rate = Math.max(0, in[0][i]);
                if (rate > 0) {
                    phase += rate / SoundFormat.SAMPLE_RATE;
                    while (phase >= 1) {
                        phase -= 1;
                        from = to;
                        to = random.nextBipolar();
                    }
                }
                double blend = 0.5 - 0.5 * Math.cos(Math.PI * phase);
                out[0][i] = (float) (from + (to - from) * blend) * in[1][i];
            }
        }
    }
}
