package xyz.volcanobay.empiric.core.sound.node;

import xyz.volcanobay.empiric.core.data.DataException;
import xyz.volcanobay.empiric.core.data.tree.DataNode;
import xyz.volcanobay.empiric.core.data.value.DataObject;
import xyz.volcanobay.empiric.core.sound.SoundFormat;
import xyz.volcanobay.empiric.core.sound.SoundNode;
import xyz.volcanobay.empiric.core.sound.SoundNodeRegistry;
import xyz.volcanobay.empiric.core.sound.SoundNodeType;
import xyz.volcanobay.empiric.core.sound.SoundRandom;

import java.util.List;

final class FilterNodes {

    private static final int MAX_MODES = 64;

    private FilterNodes() {
    }

    static void register(SoundNodeRegistry registry) {
        registry.register(SoundNodeType.of("empiric:biquad", (params, random) -> new BiquadNode(BiquadMode.parse(params.getString("mode", "lowpass")))).input("in", 0).input("frequency", 1000).input("q", 0.707f).param("mode"));
        registry.register(SoundNodeType.of("empiric:svf", (params, random) -> new StateVariableNode()).input("in", 0).input("frequency", 1000).input("q", 0.707f).output("low").output("band").output("high").output("notch"));
        registry.register(SoundNodeType.of("empiric:modal", (params, random) -> new ModalNode(params)).input("in", 0).input("pitch", 1).input("damping", 1).param("modes"));
        registry.register(SoundNodeType.of("empiric:modal_bank", FilterNodes::modalBank).input("in", 0).input("pitch", 1).input("damping", 1)
                .param("frequency", 200).param("count", 24).param("stretch", 1.3).param("spread", 0.1).param("decay", 0.1).param("high_damping", 0.5).param("rolloff", 0.7));
    }

    /**
     * Many resonances generated from a few material numbers. Each play's seed moves them slightly, the way hitting an
     * object in a different spot does, and higher modes die faster, as they do in real solids.
     */
    private static SoundNode modalBank(DataObject params, SoundRandom random) {
        int count = params.getInt("count", 24);
        if (count < 1 || count > MAX_MODES) {
            throw new DataException("Modal bank needs a count from 1 to " + MAX_MODES);
        }
        double base = params.getDouble("frequency", 200);
        double stretch = params.getDouble("stretch", 1.3);
        double spread = params.getDouble("spread", 0.1);
        double decay = Math.max(0.001, params.getDouble("decay", 0.1));
        double highDamping = Math.max(0, params.getDouble("high_damping", 0.5));
        double rolloff = params.getDouble("rolloff", 0.7);
        float[] frequencies = new float[count];
        float[] decays = new float[count];
        float[] gains = new float[count];
        double scale = 1 / StrictMath.sqrt(count);
        for (int i = 0; i < count; i++) {
            double number = i + 1;
            double ratio = StrictMath.pow(number, stretch) * (1 + spread * random.nextBipolar());
            frequencies[i] = (float) (base * ratio);
            decays[i] = (float) Math.max(0.001, decay * (0.8 + 0.4 * random.nextFloat()) / (1 + (ratio - 1) * highDamping));
            gains[i] = (float) (scale * StrictMath.pow(number, -rolloff) * (0.25 + 0.75 * random.nextFloat()) * (random.nextFloat() < 0.5f ? -1 : 1));
        }
        return new ModalNode(frequencies, decays, gains);
    }

    private enum BiquadMode {
        LOWPASS,
        HIGHPASS,
        BANDPASS,
        NOTCH;

        private static BiquadMode parse(String name) {
            return switch (name) {
                case "lowpass" -> LOWPASS;
                case "highpass" -> HIGHPASS;
                case "bandpass" -> BANDPASS;
                case "notch" -> NOTCH;
                default -> throw new DataException("Unknown biquad mode " + name);
            };
        }
    }

    private static final class BiquadNode extends SoundNode {

        private final BiquadMode mode;
        private float lastFrequency = Float.NaN;
        private float lastQ = Float.NaN;
        private float b0;
        private float b1;
        private float b2;
        private float a1;
        private float a2;
        private float z1;
        private float z2;

        private BiquadNode(BiquadMode mode) {
            this.mode = mode;
        }

        private void update(float frequency, float q) {
            if (frequency == lastFrequency && q == lastQ) {
                return;
            }
            lastFrequency = frequency;
            lastQ = q;
            double omega = 2 * StrictMath.PI * SoundMath.clampFrequency(frequency) / SoundFormat.SAMPLE_RATE;
            double sin = StrictMath.sin(omega);
            double cos = StrictMath.cos(omega);
            double alpha = sin / (2 * Math.max(0.01f, q));
            double norm = 1 / (1 + alpha);
            switch (mode) {
                case LOWPASS -> setNumerator((1 - cos) / 2, 1 - cos, (1 - cos) / 2, norm);
                case HIGHPASS -> setNumerator((1 + cos) / 2, -(1 + cos), (1 + cos) / 2, norm);
                case BANDPASS -> setNumerator(alpha, 0, -alpha, norm);
                case NOTCH -> setNumerator(1, -2 * cos, 1, norm);
            }
            a1 = (float) (-2 * cos * norm);
            a2 = (float) ((1 - alpha) * norm);
        }

        private void setNumerator(double first, double second, double third, double norm) {
            b0 = (float) (first * norm);
            b1 = (float) (second * norm);
            b2 = (float) (third * norm);
        }

        @Override
        public void process(float[][] in, float[][] out, int count) {
            for (int i = 0; i < count; i++) {
                update(in[1][i], in[2][i]);
                float x = in[0][i];
                float y = b0 * x + z1;
                z1 = SoundMath.flush(b1 * x - a1 * y + z2);
                z2 = SoundMath.flush(b2 * x - a2 * y);
                out[0][i] = y;
            }
        }
    }

    private static final class StateVariableNode extends SoundNode {

        private float lastFrequency = Float.NaN;
        private float lastQ = Float.NaN;
        private float k;
        private float a1;
        private float a2;
        private float a3;
        private float ic1;
        private float ic2;

        private void update(float frequency, float q) {
            if (frequency == lastFrequency && q == lastQ) {
                return;
            }
            lastFrequency = frequency;
            lastQ = q;
            double g = StrictMath.tan(StrictMath.PI * SoundMath.clampFrequency(frequency) / SoundFormat.SAMPLE_RATE);
            double damping = 1 / Math.max(0.01f, q);
            double first = 1 / (1 + g * (g + damping));
            k = (float) damping;
            a1 = (float) first;
            a2 = (float) (g * first);
            a3 = (float) (g * g * first);
        }

        @Override
        public void process(float[][] in, float[][] out, int count) {
            for (int i = 0; i < count; i++) {
                update(in[1][i], in[2][i]);
                float x = in[0][i];
                float v3 = x - ic2;
                float v1 = a1 * ic1 + a2 * v3;
                float v2 = ic2 + a2 * ic1 + a3 * v3;
                ic1 = SoundMath.flush(2 * v1 - ic1);
                ic2 = SoundMath.flush(2 * v2 - ic2);
                float high = x - k * v1 - v2;
                out[0][i] = v2;
                out[1][i] = v1;
                out[2][i] = high;
                out[3][i] = v2 + high;
            }
        }
    }

    private static final class ModalNode extends SoundNode {

        private final float[] frequencies;
        private final float[] decays;
        private final float[] gains;
        private final float[] feedback1;
        private final float[] feedback2;
        private final float[] inputGains;
        private final float[] y1;
        private final float[] y2;
        private float lastPitch = Float.NaN;
        private float lastDamping = Float.NaN;

        private ModalNode(float[] frequencies, float[] decays, float[] gains) {
            this.frequencies = frequencies;
            this.decays = decays;
            this.gains = gains;
            int count = frequencies.length;
            feedback1 = new float[count];
            feedback2 = new float[count];
            inputGains = new float[count];
            y1 = new float[count];
            y2 = new float[count];
        }

        private ModalNode(DataObject params) {
            DataNode modes = params.node().get("modes");
            if (modes == null) {
                throw new DataException("Modal node needs \"modes\"");
            }
            List<DataNode> elements = modes.elementsOrSelf();
            int count = elements.size();
            if (count == 0 || count > MAX_MODES) {
                throw new DataException("Modal node needs 1 to " + MAX_MODES + " modes");
            }
            frequencies = new float[count];
            decays = new float[count];
            gains = new float[count];
            feedback1 = new float[count];
            feedback2 = new float[count];
            inputGains = new float[count];
            y1 = new float[count];
            y2 = new float[count];
            for (int i = 0; i < count; i++) {
                DataObject mode = DataObject.of(elements.get(i));
                frequencies[i] = (float) mode.getDouble("frequency", 440);
                decays[i] = (float) Math.max(0.001, mode.getDouble("decay", 0.5));
                gains[i] = (float) mode.getDouble("gain", 1);
            }
        }

        private void update(float pitch, float damping) {
            if (pitch == lastPitch && damping == lastDamping) {
                return;
            }
            lastPitch = pitch;
            lastDamping = damping;
            for (int i = 0; i < frequencies.length; i++) {
                double frequency = frequencies[i] * Math.max(0, pitch);
                if (frequency <= 0 || frequency >= SoundMath.NYQUIST) {
                    feedback1[i] = 0;
                    feedback2[i] = 0;
                    inputGains[i] = 0;
                    continue;
                }
                double omega = 2 * StrictMath.PI * frequency / SoundFormat.SAMPLE_RATE;
                double radius = StrictMath.exp(-6.908 * Math.max(0, damping) / (decays[i] * SoundFormat.SAMPLE_RATE));
                feedback1[i] = (float) (2 * radius * StrictMath.cos(omega));
                feedback2[i] = (float) (-radius * radius);
                inputGains[i] = (float) (gains[i] * StrictMath.sin(omega));
            }
        }

        @Override
        public void process(float[][] in, float[][] out, int count) {
            for (int i = 0; i < count; i++) {
                update(in[1][i], in[2][i]);
                float x = in[0][i];
                float sum = 0;
                for (int mode = 0; mode < frequencies.length; mode++) {
                    float y = SoundMath.flush(feedback1[mode] * y1[mode] + feedback2[mode] * y2[mode] + inputGains[mode] * x);
                    y2[mode] = y1[mode];
                    y1[mode] = y;
                    sum += y;
                }
                out[0][i] = sum;
            }
        }
    }
}
