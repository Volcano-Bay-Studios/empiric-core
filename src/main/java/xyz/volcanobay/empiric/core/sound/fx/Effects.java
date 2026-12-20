package xyz.volcanobay.empiric.core.sound.fx;

import xyz.volcanobay.empiric.core.data.value.DataObject;
import xyz.volcanobay.empiric.core.sound.SoundFormat;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * The catalog of track effects. Each effect type names its settings, so an editor can show them without knowing the
 * effect, and mods can add their own with {@link #register}.
 */
public final class Effects {

    /** The number of bands in the {@code empiric:eq} effect. */
    public static final int EQ_BANDS = 5;
    /** The loudest boost or cut of one EQ band in decibels. */
    public static final double EQ_RANGE = 18;
    /** The id of the simple effect that turns down a track's bass or treble. */
    public static final String TONE = "empiric:tone";
    /** The id of the effect that turns a track down while another track plays. */
    public static final String DUCK = "empiric:duck";
    /** The key in a ducker's settings naming the track it listens to. */
    public static final String SOURCE = "source";

    private static final double[] EQ_FREQUENCIES = {80, 250, 1000, 4000, 12000};
    private static final Map<String, EffectType> TYPES = new LinkedHashMap<>();
    private static final Map<String, Supplier<AudioEffect>> FACTORIES = new LinkedHashMap<>();

    /**
     * One setting of an effect.
     *
     * @param key its name in the song file
     * @param label the name shown in the editor
     * @param min its lowest value
     * @param max its highest value
     * @param fallback its value until changed
     * @param unit the text after its value
     * @param log whether a slider should move through it evenly by ratio, as hearing does for frequency
     * @param choices names for a setting that picks one of several modes, or empty for a number
     */
    public record Param(String key, String label, double min, double max, double fallback, String unit, boolean log, List<String> choices) {

        static Param of(String key, String label, double min, double max, double fallback, String unit) {
            return new Param(key, label, min, max, fallback, unit, false, List.of());
        }

        static Param log(String key, String label, double min, double max, double fallback, String unit) {
            return new Param(key, label, min, max, fallback, unit, true, List.of());
        }

        static Param choice(String key, String label, String... choices) {
            return new Param(key, label, 0, choices.length - 1, 0, "", false, List.of(choices));
        }
    }

    /**
     * A kind of effect.
     *
     * @param id its id in the song file
     * @param title the name shown in the editor
     * @param params its settings
     */
    public record EffectType(String id, String title, List<Param> params) {
    }

    static {
        register(new EffectType("empiric:eq", "EQ", eqParams()), EqEffect::new);
        register(new EffectType("empiric:filter", "Filter", List.of(
                Param.choice("mode", "Mode", "Low pass", "High pass", "Band pass", "Notch"),
                Param.log("cutoff", "Cutoff", 20, 20000, 2000, " Hz"),
                Param.of("resonance", "Resonance", 0.3, 12, 0.7, ""))), FilterEffect::new);
        register(new EffectType("empiric:compressor", "Compressor", List.of(
                Param.of("threshold", "Threshold", -60, 0, -18, " dB"),
                Param.of("ratio", "Ratio", 1, 20, 4, ":1"),
                Param.log("attack", "Attack", 0.1, 200, 10, " ms"),
                Param.log("release", "Release", 10, 2000, 120, " ms"),
                Param.of("makeup", "Makeup", 0, 24, 0, " dB"))), CompressorEffect::new);
        register(new EffectType("empiric:distortion", "Distortion", List.of(
                Param.of("drive", "Drive", 0, 36, 12, " dB"),
                Param.log("tone", "Tone", 200, 20000, 8000, " Hz"),
                Param.of("mix", "Mix", 0, 1, 1, ""))), DistortionEffect::new);
        register(new EffectType("empiric:delay", "Delay", List.of(
                Param.log("time", "Time", 0.01, 2, 0.35, " s"),
                Param.of("feedback", "Feedback", 0, 0.95, 0.35, ""),
                Param.of("spread", "Spread", 0, 1, 0.3, ""),
                Param.of("mix", "Mix", 0, 1, 0.3, ""))), DelayEffect::new);
        register(new EffectType("empiric:reverb", "Reverb", List.of(
                Param.of("size", "Size", 0, 1, 0.6, ""),
                Param.of("damping", "Damping", 0, 1, 0.4, ""),
                Param.of("mix", "Mix", 0, 1, 0.25, ""))), ReverbEffect::new);
        register(new EffectType("empiric:gain", "Gain", List.of(
                Param.of("gain", "Gain", -36, 24, 0, " dB"),
                Param.of("pan", "Pan", -1, 1, 0, ""))), GainEffect::new);
        register(new EffectType("empiric:chorus", "Chorus", List.of(
                Param.log("rate", "Rate", 0.05, 8, 0.8, " Hz"),
                Param.of("depth", "Depth", 0, 1, 0.5, ""),
                Param.of("mix", "Mix", 0, 1, 0.4, ""))), ChorusEffect::new);
        register(new EffectType("empiric:phaser", "Phaser", List.of(
                Param.log("rate", "Rate", 0.03, 8, 0.4, " Hz"),
                Param.of("depth", "Depth", 0, 1, 0.7, ""),
                Param.of("feedback", "Feedback", 0, 0.9, 0.4, ""),
                Param.of("mix", "Mix", 0, 1, 0.5, ""))), PhaserEffect::new);
        register(new EffectType("empiric:bitcrusher", "Bitcrusher", List.of(
                Param.of("bits", "Bits", 1, 16, 8, ""),
                Param.of("rate", "Rate divide", 1, 40, 4, "x"),
                Param.of("mix", "Mix", 0, 1, 1, ""))), BitcrusherEffect::new);
        register(new EffectType(TONE, "Tone", List.of(
                Param.of("low", "Low", 0, 1, 1, ""),
                Param.of("high", "High", 0, 1, 1, ""))), ToneEffect::new);
        register(new EffectType(DUCK, "Ducker", List.of(
                Param.of("amount", "Amount", 0, 1, 0.7, ""),
                Param.of("threshold", "Threshold", -60, 0, -24, " dB"),
                Param.log("attack", "Attack", 0.1, 100, 3, " ms"),
                Param.log("release", "Release", 10, 2000, 180, " ms"))), DuckEffect::new);
    }

    private Effects() {
    }

    private static List<Param> eqParams() {
        List<Param> params = new ArrayList<>();
        for (int band = 1; band <= EQ_BANDS; band++) {
            params.add(Param.log("f" + band, "Band " + band + " frequency", 20, 20000, EQ_FREQUENCIES[band - 1], " Hz"));
            params.add(Param.of("g" + band, "Band " + band + " gain", -EQ_RANGE, EQ_RANGE, 0, " dB"));
            params.add(Param.log("q" + band, "Band " + band + " width", 0.2, 10, 0.9, ""));
        }
        return params;
    }

    /** Adds an effect type. A later registration with the same id replaces the earlier one. */
    public static synchronized void register(EffectType type, Supplier<AudioEffect> factory) {
        TYPES.put(type.id(), type);
        FACTORIES.put(type.id(), factory);
    }

    /** Every effect type, in menu order. */
    public static synchronized Collection<EffectType> types() {
        return List.copyOf(TYPES.values());
    }

    /** An effect type by id, or null. */
    public static synchronized EffectType type(String id) {
        return TYPES.get(id);
    }

    /** A new instance of an effect with default settings, or null for an unknown id. */
    public static synchronized AudioEffect create(String id) {
        Supplier<AudioEffect> factory = FACTORIES.get(id);
        EffectType type = TYPES.get(id);
        if (factory == null) {
            return null;
        }
        AudioEffect effect = factory.get();
        for (Param param : type.params()) {
            effect.set(param.key(), (float) param.fallback());
        }
        return effect;
    }

    /** Applies saved settings to an effect, using each setting's default where the song has none. */
    public static void configure(AudioEffect effect, String id, DataObject params) {
        EffectType type = type(id);
        if (type == null) {
            return;
        }
        for (Param param : type.params()) {
            effect.set(param.key(), (float) params.getDouble(param.key(), param.fallback()));
        }
    }

    /**
     * How an EQ's settings change each frequency.
     *
     * @param frequencies the frequencies to measure in hertz
     * @param decibels receives the change at each one
     */
    public static void eqCurve(DataObject params, double[] frequencies, double[] decibels) {
        Biquad filter = new Biquad();
        java.util.Arrays.fill(decibels, 0, frequencies.length, 0);
        for (int band = 1; band <= EQ_BANDS; band++) {
            double frequency = params.getDouble("f" + band, EQ_FREQUENCIES[band - 1]);
            double gain = params.getDouble("g" + band, 0);
            double q = params.getDouble("q" + band, 0.9);
            configureBand(filter, band, frequency, gain, q);
            for (int i = 0; i < frequencies.length; i++) {
                decibels[i] += filter.responseDb(frequencies[i]);
            }
        }
    }

    private static void configureBand(Biquad filter, int band, double frequency, double gain, double q) {
        if (band == 1) {
            filter.lowShelf(frequency, gain);
        } else if (band == EQ_BANDS) {
            filter.highShelf(frequency, gain);
        } else {
            filter.peak(frequency, gain, q);
        }
    }

    private static float decibels(float db) {
        return (float) Math.pow(10, db / 20);
    }

    /** A two pole filter holding separate state for the left and right channels. */
    static final class Biquad {

        private double b0 = 1;
        private double b1;
        private double b2;
        private double a1;
        private double a2;
        private double left1;
        private double left2;
        private double right1;
        private double right2;

        private static double omega(double frequency) {
            return 2 * Math.PI * Math.min(frequency, SoundFormat.SAMPLE_RATE * 0.49) / SoundFormat.SAMPLE_RATE;
        }

        private void set(double rawB0, double rawB1, double rawB2, double a0, double rawA1, double rawA2) {
            b0 = rawB0 / a0;
            b1 = rawB1 / a0;
            b2 = rawB2 / a0;
            a1 = rawA1 / a0;
            a2 = rawA2 / a0;
        }

        void lowpass(double frequency, double q) {
            double w = omega(frequency);
            double alpha = Math.sin(w) / (2 * q);
            double c = Math.cos(w);
            set((1 - c) / 2, 1 - c, (1 - c) / 2, 1 + alpha, -2 * c, 1 - alpha);
        }

        void highpass(double frequency, double q) {
            double w = omega(frequency);
            double alpha = Math.sin(w) / (2 * q);
            double c = Math.cos(w);
            set((1 + c) / 2, -(1 + c), (1 + c) / 2, 1 + alpha, -2 * c, 1 - alpha);
        }

        void bandpass(double frequency, double q) {
            double w = omega(frequency);
            double alpha = Math.sin(w) / (2 * q);
            set(alpha, 0, -alpha, 1 + alpha, -2 * Math.cos(w), 1 - alpha);
        }

        void notch(double frequency, double q) {
            double w = omega(frequency);
            double alpha = Math.sin(w) / (2 * q);
            double c = Math.cos(w);
            set(1, -2 * c, 1, 1 + alpha, -2 * c, 1 - alpha);
        }

        void peak(double frequency, double gain, double q) {
            double w = omega(frequency);
            double alpha = Math.sin(w) / (2 * q);
            double c = Math.cos(w);
            double a = Math.pow(10, gain / 40);
            set(1 + alpha * a, -2 * c, 1 - alpha * a, 1 + alpha / a, -2 * c, 1 - alpha / a);
        }

        void lowShelf(double frequency, double gain) {
            double w = omega(frequency);
            double c = Math.cos(w);
            double a = Math.pow(10, gain / 40);
            double beta = Math.sin(w) * Math.sqrt(a) / 0.707;
            set(a * (a + 1 - (a - 1) * c + beta), 2 * a * (a - 1 - (a + 1) * c), a * (a + 1 - (a - 1) * c - beta),
                    a + 1 + (a - 1) * c + beta, -2 * (a - 1 + (a + 1) * c), a + 1 + (a - 1) * c - beta);
        }

        void highShelf(double frequency, double gain) {
            double w = omega(frequency);
            double c = Math.cos(w);
            double a = Math.pow(10, gain / 40);
            double beta = Math.sin(w) * Math.sqrt(a) / 0.707;
            set(a * (a + 1 + (a - 1) * c + beta), -2 * a * (a - 1 + (a + 1) * c), a * (a + 1 + (a - 1) * c - beta),
                    a + 1 - (a - 1) * c + beta, 2 * (a - 1 - (a + 1) * c), a + 1 - (a - 1) * c - beta);
        }

        double responseDb(double frequency) {
            double w = omega(frequency);
            double c1 = Math.cos(w);
            double s1 = Math.sin(w);
            double c2 = Math.cos(2 * w);
            double s2 = Math.sin(2 * w);
            double numeratorReal = b0 + b1 * c1 + b2 * c2;
            double numeratorImaginary = -b1 * s1 - b2 * s2;
            double denominatorReal = 1 + a1 * c1 + a2 * c2;
            double denominatorImaginary = -a1 * s1 - a2 * s2;
            double numerator = numeratorReal * numeratorReal + numeratorImaginary * numeratorImaginary;
            double denominator = denominatorReal * denominatorReal + denominatorImaginary * denominatorImaginary;
            return 10 * Math.log10(Math.max(1e-12, numerator / Math.max(1e-12, denominator)));
        }

        void process(float[] left, float[] right, int count) {
            for (int i = 0; i < count; i++) {
                double in = left[i];
                double out = b0 * in + left1;
                left1 = b1 * in - a1 * out + left2;
                left2 = b2 * in - a2 * out;
                left[i] = (float) out;
                in = right[i];
                out = b0 * in + right1;
                right1 = b1 * in - a1 * out + right2;
                right2 = b2 * in - a2 * out;
                right[i] = (float) out;
                if (Math.abs(left1) < 1e-20) {
                    left1 = 0;
                    left2 = 0;
                }
                if (Math.abs(right1) < 1e-20) {
                    right1 = 0;
                    right2 = 0;
                }
            }
        }
    }

    private static final class EqEffect implements AudioEffect {

        private final Biquad[] bands = new Biquad[EQ_BANDS];
        private final double[] frequency = new double[EQ_BANDS];
        private final double[] gain = new double[EQ_BANDS];
        private final double[] q = new double[EQ_BANDS];

        private EqEffect() {
            for (int i = 0; i < EQ_BANDS; i++) {
                bands[i] = new Biquad();
                frequency[i] = EQ_FREQUENCIES[i];
                q[i] = 0.9;
            }
        }

        @Override
        public void set(String param, float value) {
            int band = param.charAt(1) - '1';
            if (band < 0 || band >= EQ_BANDS) {
                return;
            }
            switch (param.charAt(0)) {
                case 'f' -> frequency[band] = value;
                case 'g' -> gain[band] = value;
                case 'q' -> q[band] = value;
                default -> {
                    return;
                }
            }
            configureBand(bands[band], band + 1, frequency[band], gain[band], q[band]);
        }

        @Override
        public void process(float[] left, float[] right, int count) {
            for (int i = 0; i < EQ_BANDS; i++) {
                if (gain[i] != 0) {
                    bands[i].process(left, right, count);
                }
            }
        }
    }

    private static final class FilterEffect implements AudioEffect {

        private final Biquad filter = new Biquad();
        private int mode;
        private double cutoff = 2000;
        private double resonance = 0.7;

        @Override
        public void set(String param, float value) {
            switch (param) {
                case "mode" -> mode = Math.round(value);
                case "cutoff" -> cutoff = value;
                case "resonance" -> resonance = value;
                default -> {
                    return;
                }
            }
            switch (mode) {
                case 1 -> filter.highpass(cutoff, resonance);
                case 2 -> filter.bandpass(cutoff, resonance);
                case 3 -> filter.notch(cutoff, resonance);
                default -> filter.lowpass(cutoff, resonance);
            }
        }

        @Override
        public void process(float[] left, float[] right, int count) {
            filter.process(left, right, count);
        }
    }

    private static final class CompressorEffect implements AudioEffect {

        private float threshold = -18;
        private float ratio = 4;
        private float attack;
        private float release;
        private float makeup = 1;
        private float envelope;

        private static float coefficient(float milliseconds) {
            return (float) Math.exp(-1 / (Math.max(0.01f, milliseconds) * 0.001 * SoundFormat.SAMPLE_RATE));
        }

        @Override
        public void set(String param, float value) {
            switch (param) {
                case "threshold" -> threshold = value;
                case "ratio" -> ratio = Math.max(1, value);
                case "attack" -> attack = coefficient(value);
                case "release" -> release = coefficient(value);
                case "makeup" -> makeup = decibels(value);
                default -> {
                }
            }
        }

        @Override
        public void process(float[] left, float[] right, int count) {
            for (int i = 0; i < count; i++) {
                float level = Math.max(Math.abs(left[i]), Math.abs(right[i]));
                float coefficient = level > envelope ? attack : release;
                envelope = coefficient * envelope + (1 - coefficient) * level;
                float gain = makeup;
                if (envelope > 1e-6f) {
                    float db = (float) (20 * Math.log10(envelope));
                    if (db > threshold) {
                        gain *= decibels((threshold - db) * (1 - 1 / ratio));
                    }
                }
                left[i] *= gain;
                right[i] *= gain;
                if (envelope < 1e-9f) {
                    envelope = 0;
                }
            }
        }
    }

    private static final class DistortionEffect implements AudioEffect {

        private final Biquad tone = new Biquad();
        private final float[] dryLeft = new float[SoundFormat.BLOCK_SIZE];
        private final float[] dryRight = new float[SoundFormat.BLOCK_SIZE];
        private float drive = 4;
        private float mix = 1;

        @Override
        public void set(String param, float value) {
            switch (param) {
                case "drive" -> drive = decibels(value);
                case "tone" -> tone.lowpass(value, 0.7);
                case "mix" -> mix = value;
                default -> {
                }
            }
        }

        private float shape(float sample) {
            float driven = sample * drive;
            return (float) (Math.tanh(driven) / Math.max(1, Math.sqrt(drive)));
        }

        @Override
        public void process(float[] left, float[] right, int count) {
            System.arraycopy(left, 0, dryLeft, 0, count);
            System.arraycopy(right, 0, dryRight, 0, count);
            for (int i = 0; i < count; i++) {
                left[i] = shape(left[i]);
                right[i] = shape(right[i]);
            }
            tone.process(left, right, count);
            for (int i = 0; i < count; i++) {
                left[i] = dryLeft[i] + (left[i] - dryLeft[i]) * mix;
                right[i] = dryRight[i] + (right[i] - dryRight[i]) * mix;
            }
        }
    }

    private static final class DelayEffect implements AudioEffect {

        private static final int MAX_SAMPLES = SoundFormat.SAMPLE_RATE * 2 + 1;

        private final float[] bufferLeft = new float[MAX_SAMPLES];
        private final float[] bufferRight = new float[MAX_SAMPLES];
        private int at;
        private int delay = SoundFormat.SAMPLE_RATE / 3;
        private float feedback = 0.35f;
        private float spread = 0.3f;
        private float mix = 0.3f;

        @Override
        public void set(String param, float value) {
            switch (param) {
                case "time" -> delay = Math.max(1, Math.min(MAX_SAMPLES - 1, Math.round(value * SoundFormat.SAMPLE_RATE)));
                case "feedback" -> feedback = Math.min(0.95f, value);
                case "spread" -> spread = value;
                case "mix" -> mix = value;
                default -> {
                }
            }
        }

        @Override
        public void process(float[] left, float[] right, int count) {
            for (int i = 0; i < count; i++) {
                int read = at - delay;
                if (read < 0) {
                    read += MAX_SAMPLES;
                }
                float wetLeft = bufferLeft[read];
                float wetRight = bufferRight[read];
                float crossLeft = wetLeft * (1 - spread) + wetRight * spread;
                float crossRight = wetRight * (1 - spread) + wetLeft * spread;
                bufferLeft[at] = left[i] + crossLeft * feedback;
                bufferRight[at] = right[i] + crossRight * feedback;
                left[i] += (wetLeft - left[i]) * mix;
                right[i] += (wetRight - right[i]) * mix;
                at = at + 1 == MAX_SAMPLES ? 0 : at + 1;
            }
        }
    }

    private static final class ReverbEffect implements AudioEffect {

        private static final int[] COMBS = {1557, 1617, 1491, 1422, 1277, 1356, 1188, 1116};
        private static final int[] PASSES = {556, 441, 341, 225};
        private static final int STEREO_SPREAD = 23;
        private static final float SCALE = 48000f / 44100f;
        private static final float INPUT = 0.015f;

        private final float[][] combLeft = new float[COMBS.length][];
        private final float[][] combRight = new float[COMBS.length][];
        private final float[] stateLeft = new float[COMBS.length];
        private final float[] stateRight = new float[COMBS.length];
        private final int[] combAtLeft = new int[COMBS.length];
        private final int[] combAtRight = new int[COMBS.length];
        private final float[][] passLeft = new float[PASSES.length][];
        private final float[][] passRight = new float[PASSES.length][];
        private final int[] passAtLeft = new int[PASSES.length];
        private final int[] passAtRight = new int[PASSES.length];
        private float room = 0.87f;
        private float damping = 0.2f;
        private float mix = 0.25f;

        private ReverbEffect() {
            for (int i = 0; i < COMBS.length; i++) {
                combLeft[i] = new float[(int) (COMBS[i] * SCALE)];
                combRight[i] = new float[(int) ((COMBS[i] + STEREO_SPREAD) * SCALE)];
            }
            for (int i = 0; i < PASSES.length; i++) {
                passLeft[i] = new float[(int) (PASSES[i] * SCALE)];
                passRight[i] = new float[(int) ((PASSES[i] + STEREO_SPREAD) * SCALE)];
            }
        }

        @Override
        public void set(String param, float value) {
            switch (param) {
                case "size" -> room = 0.7f + value * 0.28f;
                case "damping" -> damping = value * 0.4f;
                case "mix" -> mix = value;
                default -> {
                }
            }
        }

        private float comb(float[] buffer, int[] positions, float[] states, int index, float input) {
            int at = positions[index];
            float out = buffer[at];
            states[index] = out * (1 - damping) + states[index] * damping;
            buffer[at] = input + states[index] * room;
            positions[index] = at + 1 == buffer.length ? 0 : at + 1;
            return out;
        }

        private static float pass(float[] buffer, int[] positions, int index, float input) {
            int at = positions[index];
            float stored = buffer[at];
            float out = stored - input;
            buffer[at] = input + stored * 0.5f;
            positions[index] = at + 1 == buffer.length ? 0 : at + 1;
            return out;
        }

        @Override
        public void process(float[] left, float[] right, int count) {
            for (int i = 0; i < count; i++) {
                float input = (left[i] + right[i]) * INPUT;
                float wetLeft = 0;
                float wetRight = 0;
                for (int c = 0; c < COMBS.length; c++) {
                    wetLeft += comb(combLeft[c], combAtLeft, stateLeft, c, input);
                    wetRight += comb(combRight[c], combAtRight, stateRight, c, input);
                }
                for (int p = 0; p < PASSES.length; p++) {
                    wetLeft = pass(passLeft[p], passAtLeft, p, wetLeft);
                    wetRight = pass(passRight[p], passAtRight, p, wetRight);
                }
                left[i] += (wetLeft - left[i]) * mix;
                right[i] += (wetRight - right[i]) * mix;
            }
        }
    }

    private static final class ChorusEffect implements AudioEffect {

        private static final int SIZE = SoundFormat.SAMPLE_RATE / 10;
        private static final float BASE = 0.012f * SoundFormat.SAMPLE_RATE;
        private static final float SWING = 0.008f * SoundFormat.SAMPLE_RATE;
        private static final double TAU = 2 * Math.PI;

        private final float[] bufferLeft = new float[SIZE];
        private final float[] bufferRight = new float[SIZE];
        private int at;
        private double phase;
        private double rate = 0.8;
        private float depth = 0.5f;
        private float mix = 0.4f;

        @Override
        public void set(String param, float value) {
            switch (param) {
                case "rate" -> rate = value;
                case "depth" -> depth = value;
                case "mix" -> mix = value;
                default -> {
                }
            }
        }

        private float read(float[] buffer, float delay) {
            float position = at - delay;
            if (position < 0) {
                position += SIZE;
            }
            int first = (int) position;
            int second = first + 1 == SIZE ? 0 : first + 1;
            float blend = position - first;
            return buffer[first] + (buffer[second] - buffer[first]) * blend;
        }

        @Override
        public void process(float[] left, float[] right, int count) {
            double step = TAU * rate / SoundFormat.SAMPLE_RATE;
            for (int i = 0; i < count; i++) {
                bufferLeft[at] = left[i];
                bufferRight[at] = right[i];
                float wetLeft = read(bufferLeft, BASE + depth * SWING * (float) (1 + Math.sin(phase)));
                float wetRight = read(bufferRight, BASE + depth * SWING * (float) (1 + Math.cos(phase)));
                left[i] += (wetLeft - left[i]) * mix;
                right[i] += (wetRight - right[i]) * mix;
                at = at + 1 == SIZE ? 0 : at + 1;
                phase += step;
                if (phase > TAU) {
                    phase -= TAU;
                }
            }
        }
    }

    private static final class PhaserEffect implements AudioEffect {

        private static final int STAGES = 6;
        private static final int UPDATE = 16;
        private static final double LOWEST = 200;
        private static final double HIGHEST = 3200;
        private static final double TAU = 2 * Math.PI;

        private final float[] stateLeft = new float[STAGES];
        private final float[] stateRight = new float[STAGES];
        private float lastLeft;
        private float lastRight;
        private float sweepLeft;
        private float sweepRight;
        private int sinceUpdate;
        private double phase;
        private double rate = 0.4;
        private float depth = 0.7f;
        private float feedback = 0.4f;
        private float mix = 0.5f;

        @Override
        public void set(String param, float value) {
            switch (param) {
                case "rate" -> rate = value;
                case "depth" -> depth = value;
                case "feedback" -> feedback = Math.min(0.9f, value);
                case "mix" -> mix = value;
                default -> {
                }
            }
        }

        private float coefficient(double sweep) {
            double centre = 0.5 + (sweep - 0.5) * depth;
            double frequency = LOWEST * Math.pow(HIGHEST / LOWEST, centre);
            double tangent = Math.tan(Math.PI * frequency / SoundFormat.SAMPLE_RATE);
            return (float) ((tangent - 1) / (tangent + 1));
        }

        private static float chain(float[] state, float input, float a) {
            float signal = input;
            for (int stage = 0; stage < STAGES; stage++) {
                float output = a * signal + state[stage];
                state[stage] = signal - a * output;
                signal = output;
            }
            return signal;
        }

        @Override
        public void process(float[] left, float[] right, int count) {
            double step = TAU * rate / SoundFormat.SAMPLE_RATE;
            for (int i = 0; i < count; i++) {
                if (sinceUpdate == 0) {
                    sweepLeft = coefficient(0.5 + 0.5 * Math.sin(phase));
                    sweepRight = coefficient(0.5 + 0.5 * Math.cos(phase));
                }
                sinceUpdate = sinceUpdate + 1 == UPDATE ? 0 : sinceUpdate + 1;
                lastLeft = chain(stateLeft, left[i] + lastLeft * feedback, sweepLeft);
                lastRight = chain(stateRight, right[i] + lastRight * feedback, sweepRight);
                if (Math.abs(lastLeft) < 1e-15f) {
                    lastLeft = 0;
                }
                if (Math.abs(lastRight) < 1e-15f) {
                    lastRight = 0;
                }
                left[i] += (lastLeft - left[i]) * mix;
                right[i] += (lastRight - right[i]) * mix;
                phase += step;
                if (phase > TAU) {
                    phase -= TAU;
                }
            }
        }
    }

    private static final class BitcrusherEffect implements AudioEffect {

        private float levels = 128;
        private float divide = 4;
        private float mix = 1;
        private float counter;
        private float heldLeft;
        private float heldRight;

        @Override
        public void set(String param, float value) {
            switch (param) {
                case "bits" -> levels = (float) Math.pow(2, Math.max(1, value) - 1);
                case "rate" -> divide = Math.max(1, value);
                case "mix" -> mix = value;
                default -> {
                }
            }
        }

        @Override
        public void process(float[] left, float[] right, int count) {
            for (int i = 0; i < count; i++) {
                counter += 1;
                if (counter >= divide) {
                    counter -= divide;
                    heldLeft = Math.round(left[i] * levels) / levels;
                    heldRight = Math.round(right[i] * levels) / levels;
                }
                left[i] += (heldLeft - left[i]) * mix;
                right[i] += (heldRight - right[i]) * mix;
            }
        }
    }

    private static final class DuckEffect implements KeyedEffect {

        private float[] key;
        private int keyAt;
        private float amount = 0.7f;
        private float threshold = decibels(-24);
        private float attack;
        private float release;
        private float envelope;

        private static float coefficient(float milliseconds) {
            return (float) Math.exp(-1 / (Math.max(0.01f, milliseconds) * 0.001 * SoundFormat.SAMPLE_RATE));
        }

        @Override
        public void setKey(float[] levels) {
            key = levels;
        }

        @Override
        public void set(String param, float value) {
            switch (param) {
                case "amount" -> amount = value;
                case "threshold" -> threshold = decibels(value);
                case "attack" -> attack = coefficient(value);
                case "release" -> release = coefficient(value);
                default -> {
                }
            }
        }

        @Override
        public void process(float[] left, float[] right, int count) {
            float[] levels = key;
            if (levels == null) {
                return;
            }
            for (int i = 0; i < count; i++) {
                float target = Math.min(1, levels[keyAt] / threshold);
                keyAt = keyAt + 1 == levels.length ? 0 : keyAt + 1;
                float coefficient = target > envelope ? attack : release;
                envelope = coefficient * envelope + (1 - coefficient) * target;
                float gain = 1 - amount * envelope;
                left[i] *= gain;
                right[i] *= gain;
                if (envelope < 1e-9f) {
                    envelope = 0;
                }
            }
        }
    }

    private static final class ToneEffect implements AudioEffect {

        private static final float LOW_CROSSOVER = (float) (1 - Math.exp(-2 * Math.PI * 250 / SoundFormat.SAMPLE_RATE));
        private static final float HIGH_CROSSOVER = (float) (1 - Math.exp(-2 * Math.PI * 3000 / SoundFormat.SAMPLE_RATE));

        private final float[] lows = new float[2];
        private final float[] highs = new float[2];
        private float low = 1;
        private float high = 1;

        @Override
        public void set(String param, float value) {
            switch (param) {
                case "low" -> low = value;
                case "high" -> high = value;
                default -> {
                }
            }
        }

        private void side(float[] samples, int side, int count) {
            float lowState = lows[side];
            float highState = highs[side];
            for (int i = 0; i < count; i++) {
                float in = samples[i];
                lowState += (in - lowState) * LOW_CROSSOVER;
                highState += (in - highState) * HIGH_CROSSOVER;
                samples[i] = lowState * low + (highState - lowState) + (in - highState) * high;
            }
            lows[side] = Math.abs(lowState) < 1e-15f ? 0 : lowState;
            highs[side] = Math.abs(highState) < 1e-15f ? 0 : highState;
        }

        @Override
        public void process(float[] left, float[] right, int count) {
            side(left, 0, count);
            side(right, 1, count);
        }
    }

    private static final class GainEffect implements AudioEffect {

        private float gain = 1;
        private float pan;

        @Override
        public void set(String param, float value) {
            if (param.equals("gain")) {
                gain = decibels(value);
            } else if (param.equals("pan")) {
                pan = value;
            }
        }

        @Override
        public void process(float[] left, float[] right, int count) {
            float leftGain = gain * Math.min(1, 1 - pan);
            float rightGain = gain * Math.min(1, 1 + pan);
            for (int i = 0; i < count; i++) {
                left[i] *= leftGain;
                right[i] *= rightGain;
            }
        }
    }
}
