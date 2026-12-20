package xyz.volcanobay.empiric.core.sound.node;

import xyz.volcanobay.empiric.core.data.value.DataObject;
import xyz.volcanobay.empiric.core.sound.SoundFormat;
import xyz.volcanobay.empiric.core.sound.SoundNode;
import xyz.volcanobay.empiric.core.sound.SoundNodeRegistry;
import xyz.volcanobay.empiric.core.sound.SoundNodeType;
import xyz.volcanobay.empiric.core.sound.SoundRandom;
import xyz.volcanobay.empiric.core.sound.SoundSamples;

/** Nodes that play recordings from {@link SoundSamples}. A recording that isn't loaded plays as silence. */
final class SampleNodes {

    private static final float[] EMPTY = new float[0];
    private static final int MAX_GRAINS = 32;
    private static final float MIN_GRAIN_SECONDS = 0.002f;
    private static final float TRIGGER_LEVEL = 0.5f;

    private SampleNodes() {
    }

    static void register(SoundNodeRegistry registry) {
        registry.register(SoundNodeType.of("empiric:sample", (params, random) -> new SampleNode(params))
                .input("speed", 1).input("amplitude", 1).input("trigger", 1).param("sample").param("loop", 0));
        registry.register(SoundNodeType.of("empiric:granular", SampleNodes::granular)
                .input("position", 0).input("spread", 0.05f).input("grain", 0.06f).input("density", 40).input("pitch", 1).input("amplitude", 1).param("sample"));
    }

    private static SoundNode granular(DataObject params, SoundRandom random) {
        return new GranularNode(recording(params), random);
    }

    private static float[] recording(DataObject params) {
        float[] found = SoundSamples.get(params.getString("sample", ""));
        return found == null ? EMPTY : found;
    }

    private static float read(float[] samples, double position) {
        int index = (int) position;
        if (index < 0 || index >= samples.length) {
            return 0;
        }
        float next = index + 1 < samples.length ? samples[index + 1] : 0;
        return samples[index] + (next - samples[index]) * (float) (position - index);
    }

    /** Plays a recording once or on a loop, at any speed, restarting when {@code trigger} rises. */
    private static final class SampleNode extends SoundNode {

        private final float[] samples;
        private final boolean loop;
        private double position;
        private boolean triggered;

        private SampleNode(DataObject params) {
            samples = recording(params);
            loop = params.getDouble("loop", 0) != 0;
        }

        @Override
        public void process(float[][] in, float[][] out, int count) {
            for (int i = 0; i < count; i++) {
                boolean high = in[2][i] > TRIGGER_LEVEL;
                if (high && !triggered) {
                    position = 0;
                }
                triggered = high;
                out[0][i] = read(samples, position) * in[1][i];
                position += Math.max(0, in[0][i]);
                if (loop && samples.length > 0) {
                    position %= samples.length;
                }
            }
        }
    }

    /**
     * Builds a texture from many short overlapping slices of a recording. {@code position} picks where from 0 to 1,
     * {@code spread} scatters it, {@code grain} is each slice in seconds and {@code density} is slices per second.
     */
    private static final class GranularNode extends SoundNode {

        private final float[] samples;
        private final SoundRandom random;
        private final double[] positions = new double[MAX_GRAINS];
        private final float[] steps = new float[MAX_GRAINS];
        private final int[] ages = new int[MAX_GRAINS];
        private final int[] lengths = new int[MAX_GRAINS];
        private float pending;

        private GranularNode(float[] samples, SoundRandom random) {
            this.samples = samples;
            this.random = random;
        }

        @Override
        public void process(float[][] in, float[][] out, int count) {
            for (int i = 0; i < count; i++) {
                float seconds = Math.max(MIN_GRAIN_SECONDS, in[2][i]);
                float density = Math.max(0, in[3][i]);
                pending += density / SoundFormat.SAMPLE_RATE;
                while (pending >= 1) {
                    pending -= 1;
                    spawn(in[0][i], in[1][i], seconds, in[4][i]);
                }
                float sum = 0;
                for (int grain = 0; grain < MAX_GRAINS; grain++) {
                    if (lengths[grain] == 0) {
                        continue;
                    }
                    float phase = ages[grain] / (float) lengths[grain];
                    float window = 4 * phase * (1 - phase);
                    sum += read(samples, positions[grain]) * window;
                    positions[grain] += steps[grain];
                    ages[grain]++;
                    if (ages[grain] >= lengths[grain]) {
                        lengths[grain] = 0;
                    }
                }
                float overlap = Math.max(1, density * seconds);
                out[0][i] = sum * in[5][i] / (float) StrictMath.sqrt(overlap);
            }
        }

        private void spawn(float position, float spread, float seconds, float pitch) {
            float scatter = spread * random.nextBipolar();
            float jitter = random.nextFloat();
            if (samples.length == 0) {
                return;
            }
            for (int grain = 0; grain < MAX_GRAINS; grain++) {
                if (lengths[grain] != 0) {
                    continue;
                }
                float where = Math.max(0, Math.min(1, position + scatter));
                positions[grain] = where * (samples.length - 1);
                steps[grain] = Math.max(0, pitch);
                ages[grain] = 0;
                lengths[grain] = Math.max(2, Math.round(seconds * (0.8f + 0.4f * jitter) * SoundFormat.SAMPLE_RATE));
                return;
            }
        }
    }
}
