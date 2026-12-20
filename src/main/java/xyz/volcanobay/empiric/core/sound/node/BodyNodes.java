package xyz.volcanobay.empiric.core.sound.node;

import xyz.volcanobay.empiric.core.data.DataException;
import xyz.volcanobay.empiric.core.data.tree.DataNode;
import xyz.volcanobay.empiric.core.data.value.DataObject;
import xyz.volcanobay.empiric.core.sound.SoundFormat;
import xyz.volcanobay.empiric.core.sound.SoundNode;
import xyz.volcanobay.empiric.core.sound.SoundNodeRegistry;
import xyz.volcanobay.empiric.core.sound.SoundNodeType;
import xyz.volcanobay.empiric.core.sound.SoundRandom;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Instrument bodies, like the wooden box of a violin or guitar that takes the thin sound of a string and gives it warmth,
 * character and loudness.
 */
final class BodyNodes {

    static final int PARTITION = 128;
    private static final int SIZE = PARTITION * 2;
    private static final double MAX_LENGTH = 1;
    private static final int MAX_MODES = 2000;
    private static final double MAX_ROOM_DELAY = 0.06;
    private static final Map<DataObject, Kernel> KERNELS = new WeakHashMap<>();

    private BodyNodes() {
    }

    static void register(SoundNodeRegistry registry) {
        registry.register(SoundNodeType.of("empiric:body", (params, random) -> new BodyNode(kernel(params))).input("in", 0)
                .param("modes").param("count", 300).param("low", 650).param("high", 9000).param("q", 30).param("hill", 2500)
                .param("hill_gain", 8).param("hill_width", 0.6).param("rolloff", 12).param("room", 0).param("direct", 0)
                .param("length", 0.12).param("seed", 1)
                .memory(params -> 4 * samples(params.getDouble("length", 0.12))));
    }

    private static int samples(double length) {
        double seconds = Math.max(0, Math.min(MAX_LENGTH, length));
        int partitions = Math.max(2, (int) Math.ceil(seconds * SoundFormat.SAMPLE_RATE / PARTITION));
        return partitions * PARTITION;
    }

    private static Kernel kernel(DataObject params) {
        synchronized (KERNELS) {
            Kernel kernel = KERNELS.get(params);
            if (kernel == null) {
                kernel = new Kernel(response(params));
                KERNELS.put(params, kernel);
            }
            return kernel;
        }
    }

    /**
     * Builds the sound a body makes when it is struck once. A few named resonances give the instrument its identity,
     * hundreds of random ones above them give it the dense, uneven colour of real wood, and optional early echoes
     * place it in a small room. The result is scaled so the body neither boosts nor cuts the overall level.
     */
    static float[] response(DataObject params) {
        int length = samples(params.getDouble("length", 0.12));
        int count = params.getInt("count", 300);
        if (count < 0 || count > MAX_MODES) {
            throw new DataException("Body needs a count from 0 to " + MAX_MODES);
        }
        double low = Math.max(20, params.getDouble("low", 650));
        double high = Math.min(SoundFormat.SAMPLE_RATE * 0.45, params.getDouble("high", 9000));
        double q = Math.max(1, params.getDouble("q", 30));
        double hill = Math.max(20, params.getDouble("hill", 2500));
        double hillGain = params.getDouble("hill_gain", 8);
        double hillWidth = Math.max(0.05, params.getDouble("hill_width", 0.6));
        double rolloff = Math.max(0, params.getDouble("rolloff", 12));
        double room = Math.max(0, Math.min(1, params.getDouble("room", 0)));
        SoundRandom random = new SoundRandom(params.getInt("seed", 1));
        double[] response = new double[length];

        DataNode named = params.node().get("modes");
        if (named != null) {
            List<DataNode> elements = named.elementsOrSelf();
            for (DataNode element : elements) {
                DataObject mode = DataObject.of(element);
                double frequency = mode.getDouble("frequency", 440);
                double decay = Math.max(0.001, mode.getDouble("decay", 0.1));
                addMode(response, frequency, decay, mode.getDouble("gain", 1) / Math.sqrt(decay), random.nextFloat());
            }
        }
        for (int i = 0; i < count && high > low; i++) {
            double frequency = low + (high - low) * random.nextFloat();
            double decay = 2.2 * q * (0.6 + 0.8 * random.nextFloat()) / frequency;
            double octaves = Math.log(frequency / hill) / Math.log(2);
            double decibels = hillGain * Math.exp(-0.5 * octaves * octaves / (hillWidth * hillWidth)) - rolloff * Math.max(0, octaves - 0.6);
            double gain = Math.pow(10, decibels / 20) * (0.3 + 0.7 * random.nextFloat()) * (random.nextFloat() < 0.5f ? -1 : 1);
            addMode(response, frequency, decay, gain * 0.1 / Math.sqrt(decay), random.nextFloat());
        }
        if (room > 0) {
            addRoom(response, room, random);
        }
        normalise(response);
        response[0] += params.getDouble("direct", 0);
        float[] result = new float[length];
        for (int i = 0; i < length; i++) {
            result[i] = (float) response[i];
        }
        return result;
    }

    private static void addMode(double[] response, double frequency, double decay, double gain, float phase) {
        if (frequency <= 0 || frequency >= SoundFormat.SAMPLE_RATE * 0.5) {
            return;
        }
        double omega = 2 * Math.PI * frequency / SoundFormat.SAMPLE_RATE;
        double fade = Math.pow(10, -3 / (decay * SoundFormat.SAMPLE_RATE));
        double start = 2 * Math.PI * phase;
        double cosine = Math.cos(omega);
        double sine = Math.sin(omega);
        double real = Math.cos(start) * gain;
        double imaginary = Math.sin(start) * gain;
        for (int n = 0; n < response.length; n++) {
            response[n] += imaginary;
            double nextReal = (real * cosine - imaginary * sine) * fade;
            imaginary = (real * sine + imaginary * cosine) * fade;
            real = nextReal;
        }
    }

    private static void addRoom(double[] response, double room, SoundRandom random) {
        int length = response.length;
        double[] echoes = new double[length];
        int latest = (int) Math.min(length * 0.7, MAX_ROOM_DELAY * SoundFormat.SAMPLE_RATE);
        int first = (int) (0.004 * SoundFormat.SAMPLE_RATE);
        for (int reflection = 0; reflection < 24 && latest > first; reflection++) {
            int delay = first + (int) ((latest - first) * random.nextFloat());
            double strength = room * 0.55 * (1 - (double) delay / (latest + 1)) * (random.nextFloat() < 0.5f ? -1 : 1);
            for (int n = delay; n < length; n++) {
                echoes[n] += strength * response[n - delay];
            }
        }
        double smoothed = 0;
        for (int n = 0; n < length; n++) {
            smoothed += 0.45 * (echoes[n] - smoothed);
            response[n] += smoothed;
        }
        int taper = length / 5;
        for (int n = length - taper; n < length; n++) {
            double x = (double) (length - n) / taper;
            response[n] *= 0.5 - 0.5 * Math.cos(Math.PI * x);
        }
    }

    private static void normalise(double[] response) {
        double energy = 0;
        for (double value : response) {
            energy += value * value;
        }
        if (energy <= 0) {
            return;
        }
        double scale = 1 / Math.sqrt(energy);
        for (int i = 0; i < response.length; i++) {
            response[i] *= scale;
        }
    }

    /** A body response cut into blocks, with each block after the first already turned into frequencies. */
    private static final class Kernel {

        private final float[] head;
        private final float[][] real;
        private final float[][] imaginary;

        private Kernel(float[] response) {
            head = new float[PARTITION];
            System.arraycopy(response, 0, head, 0, PARTITION);
            int partitions = response.length / PARTITION - 1;
            real = new float[partitions][SIZE];
            imaginary = new float[partitions][SIZE];
            for (int p = 0; p < partitions; p++) {
                System.arraycopy(response, (p + 1) * PARTITION, real[p], 0, PARTITION);
                Fft.transform(real[p], imaginary[p], false);
            }
        }
    }

    /**
     * Passes a signal through an instrument body by convolution. Every input sample sets off the body's whole
     * response, and all of them overlap. The first block of the response is applied directly and the rest through
     * the frequency domain, so the body adds no delay and stays affordable.
     *
     * <p>Parameters, read once when the sound loads:
     * <ul>
     *     <li>{@code modes}: the body's signature resonances, each {@code frequency} in Hz, {@code decay} in seconds
     *     and {@code gain}</li>
     *     <li>{@code count}: how many random resonances fill the range from {@code low} to {@code high} Hz</li>
     *     <li>{@code q}: how sharp the random resonances are. Higher rings longer.</li>
     *     <li>{@code hill}, {@code hill_gain} and {@code hill_width}: a broad boost in Hz, decibels and octaves, like
     *     the presence a violin's bridge adds near 2.5 kHz</li>
     *     <li>{@code rolloff}: decibels lost per octave above the hill</li>
     *     <li>{@code room}: from 0 to 1, how much of a small room's early echoes to add</li>
     *     <li>{@code direct}: how much of the input to pass straight through</li>
     *     <li>{@code length}: seconds of response kept, up to 1. Longer costs more.</li>
     *     <li>{@code seed}: picks the random resonances, so the same seed is the same instrument</li>
     * </ul>
     */
    private static final class BodyNode extends SoundNode {

        private final Kernel kernel;
        private final float[] history = new float[PARTITION * 2];
        private final float[] block = new float[PARTITION];
        private final float[][] inputReal;
        private final float[][] inputImaginary;
        private final float[] sumReal = new float[SIZE];
        private final float[] sumImaginary = new float[SIZE];
        private final float[] later = new float[PARTITION];
        private final float[] overlap = new float[PARTITION];
        private int historyIndex;
        private int fill;
        private int newest;

        private BodyNode(Kernel kernel) {
            this.kernel = kernel;
            int partitions = kernel.real.length;
            inputReal = new float[partitions][SIZE];
            inputImaginary = new float[partitions][SIZE];
        }

        @Override
        public void process(float[][] in, float[][] out, int count) {
            float[] head = kernel.head;
            for (int i = 0; i < count; i++) {
                float x = in[0][i];
                history[historyIndex] = x;
                history[historyIndex + PARTITION] = x;
                float sum = later[fill];
                int start = historyIndex + PARTITION;
                for (int k = 0; k < PARTITION; k++) {
                    sum += head[k] * history[start - k];
                }
                historyIndex = historyIndex + 1 == PARTITION ? 0 : historyIndex + 1;
                block[fill] = x;
                fill++;
                out[0][i] = SoundMath.flush(sum);
                if (fill == PARTITION) {
                    fill = 0;
                    convolveBlock();
                }
            }
        }

        private void convolveBlock() {
            int partitions = kernel.real.length;
            if (partitions == 0) {
                return;
            }
            newest = newest + 1 == partitions ? 0 : newest + 1;
            float[] real = inputReal[newest];
            float[] imaginary = inputImaginary[newest];
            System.arraycopy(block, 0, real, 0, PARTITION);
            Arrays.fill(real, PARTITION, SIZE, 0);
            Arrays.fill(imaginary, 0);
            Fft.transform(real, imaginary, false);
            Arrays.fill(sumReal, 0);
            Arrays.fill(sumImaginary, 0);
            for (int p = 0; p < partitions; p++) {
                int slot = newest - p;
                if (slot < 0) {
                    slot += partitions;
                }
                float[] xr = inputReal[slot];
                float[] xi = inputImaginary[slot];
                float[] hr = kernel.real[p];
                float[] hi = kernel.imaginary[p];
                for (int k = 0; k < SIZE; k++) {
                    sumReal[k] += xr[k] * hr[k] - xi[k] * hi[k];
                    sumImaginary[k] += xr[k] * hi[k] + xi[k] * hr[k];
                }
            }
            Fft.transform(sumReal, sumImaginary, true);
            for (int k = 0; k < PARTITION; k++) {
                later[k] = sumReal[k] + overlap[k];
                overlap[k] = sumReal[PARTITION + k];
            }
        }
    }

    /** A small in-place fast Fourier transform for power-of-two sizes. */
    static final class Fft {

        private Fft() {
        }

        /**
         * Transforms complex values in place. The inverse also divides by the size, so a round trip returns the input.
         *
         * @param real the real parts, a power of two long
         * @param imaginary the imaginary parts, the same length
         * @param inverse whether to go from frequencies back to samples
         */
        static void transform(float[] real, float[] imaginary, boolean inverse) {
            int size = real.length;
            for (int i = 1, j = 0; i < size; i++) {
                int bit = size >> 1;
                while ((j & bit) != 0) {
                    j ^= bit;
                    bit >>= 1;
                }
                j |= bit;
                if (i < j) {
                    float swap = real[i];
                    real[i] = real[j];
                    real[j] = swap;
                    swap = imaginary[i];
                    imaginary[i] = imaginary[j];
                    imaginary[j] = swap;
                }
            }
            for (int length = 2; length <= size; length <<= 1) {
                double angle = 2 * Math.PI / length * (inverse ? 1 : -1);
                double stepReal = Math.cos(angle);
                double stepImaginary = Math.sin(angle);
                int half = length >> 1;
                for (int start = 0; start < size; start += length) {
                    double turnReal = 1;
                    double turnImaginary = 0;
                    for (int k = 0; k < half; k++) {
                        int a = start + k;
                        int b = a + half;
                        float br = (float) (real[b] * turnReal - imaginary[b] * turnImaginary);
                        float bi = (float) (real[b] * turnImaginary + imaginary[b] * turnReal);
                        real[b] = real[a] - br;
                        imaginary[b] = imaginary[a] - bi;
                        real[a] += br;
                        imaginary[a] += bi;
                        double nextReal = turnReal * stepReal - turnImaginary * stepImaginary;
                        turnImaginary = turnReal * stepImaginary + turnImaginary * stepReal;
                        turnReal = nextReal;
                    }
                }
            }
            if (inverse) {
                float scale = 1f / size;
                for (int i = 0; i < size; i++) {
                    real[i] *= scale;
                    imaginary[i] *= scale;
                }
            }
        }
    }
}
