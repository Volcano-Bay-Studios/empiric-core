package xyz.volcanobay.empiric.core.sound.node;

import xyz.volcanobay.empiric.core.data.DataException;
import xyz.volcanobay.empiric.core.data.value.DataObject;
import xyz.volcanobay.empiric.core.sound.SoundFormat;
import xyz.volcanobay.empiric.core.sound.SoundNode;
import xyz.volcanobay.empiric.core.sound.SoundNodeRegistry;
import xyz.volcanobay.empiric.core.sound.SoundNodeType;

final class DelayNodes {

    private static final float MAX_FEEDBACK = 0.999f;

    private DelayNodes() {
    }

    static void register(SoundNodeRegistry registry) {
        registry.register(SoundNodeType.of("empiric:delay", (params, random) -> new FeedbackDelayNode(bufferSize(params))).input("in", 0).input("time", 0.1f).input("feedback", 0).param("max_time", 1).memory(DelayNodes::bufferSize));
        registry.register(SoundNodeType.of("empiric:comb", (params, random) -> new FeedbackDelayNode(bufferSize(params))).input("in", 0).input("time", 0.03f).input("feedback", 0.7f).param("max_time", 1).memory(DelayNodes::bufferSize));
        registry.register(SoundNodeType.of("empiric:allpass", (params, random) -> new AllpassNode(bufferSize(params))).input("in", 0).input("time", 0.005f).input("gain", 0.5f).param("max_time", 1).memory(DelayNodes::bufferSize));
    }

    private static int bufferSize(DataObject params) {
        double seconds = params.getDouble("max_time", 1);
        if (!(seconds > 0) || seconds > 10) {
            throw new DataException("Delay max_time must be above 0 and at most 10 seconds");
        }
        return (int) Math.ceil(seconds * SoundFormat.SAMPLE_RATE) + 2;
    }

    private abstract static class RingNode extends SoundNode {

        private final float[] buffer;
        private int write;

        private RingNode(int size) {
            buffer = new float[size];
        }

        protected float read(float seconds) {
            double delay = Math.max(1, Math.min(buffer.length - 2, seconds * (double) SoundFormat.SAMPLE_RATE));
            int whole = (int) delay;
            float fraction = (float) (delay - whole);
            float near = buffer[wrap(write - whole)];
            float far = buffer[wrap(write - whole - 1)];
            return near + (far - near) * fraction;
        }

        protected void push(float value) {
            buffer[write] = SoundMath.flush(value);
            write = wrap(write + 1);
        }

        private int wrap(int index) {
            if (index < 0) {
                return index + buffer.length;
            }
            return index >= buffer.length ? index - buffer.length : index;
        }
    }

    private static final class FeedbackDelayNode extends RingNode {

        private FeedbackDelayNode(int size) {
            super(size);
        }

        @Override
        public void process(float[][] in, float[][] out, int count) {
            for (int i = 0; i < count; i++) {
                float delayed = read(in[1][i]);
                float feedback = Math.max(-MAX_FEEDBACK, Math.min(MAX_FEEDBACK, in[2][i]));
                push(in[0][i] + delayed * feedback);
                out[0][i] = delayed;
            }
        }
    }

    private static final class AllpassNode extends RingNode {

        private AllpassNode(int size) {
            super(size);
        }

        @Override
        public void process(float[][] in, float[][] out, int count) {
            for (int i = 0; i < count; i++) {
                float delayed = read(in[1][i]);
                float gain = Math.max(-MAX_FEEDBACK, Math.min(MAX_FEEDBACK, in[2][i]));
                float mixed = in[0][i] + delayed * gain;
                push(mixed);
                out[0][i] = delayed - mixed * gain;
            }
        }
    }
}
