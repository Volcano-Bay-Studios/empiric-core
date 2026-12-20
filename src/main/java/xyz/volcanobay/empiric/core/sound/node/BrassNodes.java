package xyz.volcanobay.empiric.core.sound.node;

import xyz.volcanobay.empiric.core.sound.SoundFormat;
import xyz.volcanobay.empiric.core.sound.SoundNode;
import xyz.volcanobay.empiric.core.sound.SoundNodeRegistry;
import xyz.volcanobay.empiric.core.sound.SoundNodeType;
import xyz.volcanobay.empiric.core.sound.SoundRandom;

/**
 * Brass instruments simulated as a player's lips buzzing into a tube, so their tone comes from physics instead of
 * filtered waveforms.
 */
final class BrassNodes {

    static final double LOWEST = 25;
    private static final double HIGHEST = 2500;
    private static final int LINE = (int) Math.ceil(1.1 * SoundFormat.SAMPLE_RATE / LOWEST) + 8;
    private static final double LIP_Q = 30;
    private static final double LIP_GAIN = 60;
    private static final double REFLECTION = 0.97;
    private static final double LOSS_HARMONICS = 8;
    private static final double MOUTH = 0.3;
    private static final double DC_POLE = 0.9995;
    private static final double PRESSURE_SMOOTHING = 0.002;
    private static final double RETUNE_STEP = 0.002;
    private static final int STEEPEN_CENTER = 320;
    private static final int STEEPEN_LINE = 2 * STEEPEN_CENTER + 8;
    private static final double STEEPEN_LIMIT = 0.95;
    private static final double STEEPEN_RELEASE = Math.exp(-1 / (0.04 * SoundFormat.SAMPLE_RATE));
    private static final double[] TUNING_FREQUENCY = {44, 65, 87, 131, 175, 262, 466, 700, 932};
    private static final double[] TUNING_PRESSURE = {0.2, 0.3, 0.45, 0.6, 0.8, 1};
    private static final double[][] TUNING_CENTS = {
            {48.7, 62.3, 64.2, 58.6, 54.4, 54.8},
            {47.6, 56.5, 56.8, 52.6, 50.7, 51.4},
            {45.5, 54.1, 54.5, 50.4, 49.2, 50.1},
            {43.7, 52.2, 52.4, 48.9, 48.2, 49.3},
            {42.7, 51.3, 51.9, 48.7, 48.3, 49.4},
            {42.2, 51.0, 52.1, 49.4, 49.1, 50.3},
            {42.5, 52.1, 54.6, 52.9, 52.6, 53.8},
            {43.5, 54.2, 58.2, 57.8, 57.4, 58.6},
            {44.7, 56.4, 61.8, 62.6, 62.2, 63.4}};

    private BrassNodes() {
    }

    static void register(SoundNodeRegistry registry) {
        registry.register(SoundNodeType.of("empiric:lip_brass", (params, random) -> new LipNode(random))
                .input("frequency", 440).input("pressure", 0.5f).input("lip", 1).input("noise", 0.02f)
                .memory(params -> LINE));
        registry.register(SoundNodeType.of("empiric:steepen", (params, random) -> new SteepenNode())
                .input("in", 0).input("amount", 0.5f)
                .memory(params -> STEEPEN_LINE));
    }

    /**
     * How many cents sharp the lips pull a note at a frequency and breath pressure, measured across the range. The
     * model is tuned down by this much so notes stay in tune from soft to loud.
     */
    static double sharpness(double frequency, double pressure) {
        double octave = Math.log(frequency) / Math.log(2);
        int row = 0;
        while (row < TUNING_FREQUENCY.length - 2 && octave > Math.log(TUNING_FREQUENCY[row + 1]) / Math.log(2)) {
            row++;
        }
        double low = Math.log(TUNING_FREQUENCY[row]) / Math.log(2);
        double high = Math.log(TUNING_FREQUENCY[row + 1]) / Math.log(2);
        double across = Math.max(0, Math.min(1, (octave - low) / (high - low)));
        int column = 0;
        while (column < TUNING_PRESSURE.length - 2 && pressure > TUNING_PRESSURE[column + 1]) {
            column++;
        }
        double down = Math.max(0, Math.min(1, (pressure - TUNING_PRESSURE[column]) / (TUNING_PRESSURE[column + 1] - TUNING_PRESSURE[column])));
        double first = TUNING_CENTS[row][column] + (TUNING_CENTS[row][column + 1] - TUNING_CENTS[row][column]) * down;
        double second = TUNING_CENTS[row + 1][column] + (TUNING_CENTS[row + 1][column + 1] - TUNING_CENTS[row + 1][column]) * down;
        return first + (second - first) * across;
    }

    /**
     * The brassy blare of a loud brass instrument. In a long tube the high-pressure parts of a loud sound wave travel
     * a little faster than the low-pressure parts, so each wave sharpens towards a shockwave on its way to the bell
     * and gains bright upper harmonics. Soft playing barely changes, and loud playing turns brassy.
     *
     * <p>The inputs are {@code in}, the sound inside the tube, and {@code amount} from 0 (no change) to 1 (the waves just
     * reach a shockwave). The output is delayed by a fixed {@value #STEEPEN_CENTER} samples.
     */
    private static final class SteepenNode extends SoundNode {

        private final float[] line = new float[STEEPEN_LINE];
        private int write;
        private double previous;
        private double mean;
        private double slope;

        @Override
        public void process(float[][] in, float[][] out, int count) {
            for (int i = 0; i < count; i++) {
                double x = in[0][i];
                line[write] = (float) x;
                double change = Math.abs(x - previous);
                previous = x;
                slope = SoundMath.flush((float) Math.max(change, slope * STEEPEN_RELEASE));
                mean += 0.001 * (x - mean);
                double amount = Math.max(0, Math.min(1, in[1][i]));
                double shift = 0;
                if (slope > 1e-9) {
                    shift = amount * STEEPEN_LIMIT / slope * (x - mean);
                    shift = Math.max(4 - STEEPEN_CENTER, Math.min(STEEPEN_CENTER - 4, shift));
                }
                out[0][i] = read(STEEPEN_CENTER - shift);
                write = write + 1 == STEEPEN_LINE ? 0 : write + 1;
            }
        }

        private float read(double delay) {
            int whole = (int) delay;
            double x = delay - whole;
            float before = at(whole - 1);
            float here = at(whole);
            float next = at(whole + 1);
            float after = at(whole + 2);
            double first = -x * (x - 1) * (x - 2) / 6;
            double second = (x + 1) * (x - 1) * (x - 2) / 2;
            double third = -(x + 1) * x * (x - 2) / 2;
            double fourth = (x + 1) * x * (x - 1) / 6;
            return (float) (first * before + second * here + third * next + fourth * after);
        }

        private float at(int delay) {
            int index = write - delay;
            return line[index < 0 ? index + STEEPEN_LINE : index];
        }
    }

    /**
     * Lips buzzing into a brass tube. Breath pushes the lips open, the pressure wave travels down the tube and back,
     * and when it returns it pushes the lips closed again. The lips only buzz at a pitch the tube supports, which is
     * why brass players move between notes in jumps.
     *
     * <p>The inputs are {@code frequency} in Hz, {@code pressure} of the player's breath from 0 to 1 (more is louder and
     * brighter), {@code lip} for how tight the lips are compared with the note, where 1 is tuned to it, and
     * {@code noise} for breath turbulence. The output is the sound inside the tube, before the bell shapes it.
     */
    private static final class LipNode extends SoundNode {

        private final float[] bore = new float[LINE];
        private final SoundRandom random;
        private int write;
        private double lastFrequency = -1;
        private double lastLip = -1;
        private double lastPressure = -1;
        private double delay;
        private double pole;
        private double feedback1;
        private double feedback2;
        private double gain;
        private double lipOut1;
        private double lipOut2;
        private double smoothed;
        private double dcIn;
        private double dcOut;
        private float breath;
        private double steadyPressure;

        private LipNode(SoundRandom random) {
            this.random = random;
        }

        @Override
        public void process(float[][] in, float[][] out, int count) {
            for (int i = 0; i < count; i++) {
                double frequency = Math.max(LOWEST, Math.min(HIGHEST, in[0][i]));
                double lip = Math.max(0.25, Math.min(4, in[2][i]));
                double pressure = Math.max(0, in[1][i]);
                steadyPressure += PRESSURE_SMOOTHING * (pressure - steadyPressure);
                if (frequency != lastFrequency || lip != lastLip || Math.abs(steadyPressure - lastPressure) > RETUNE_STEP) {
                    retune(frequency, lip);
                }
                smoothed = (1 - pole) * read(delay) + pole * smoothed;
                double returning = smoothed;
                breath += 0.2f * (random.nextBipolar() - breath);
                double mouth = MOUTH * pressure * (1 + in[3][i] * breath);
                double borePressure = REFLECTION * returning;
                double opening = lips(mouth - borePressure);
                opening *= opening;
                if (opening > 1) {
                    opening = 1;
                }
                double next = opening * mouth + (1 - opening) * borePressure;
                double blocked = next - dcIn + DC_POLE * dcOut;
                dcIn = next;
                dcOut = SoundMath.flush((float) blocked);
                bore[write] = (float) dcOut;
                write = write + 1 == LINE ? 0 : write + 1;
                out[0][i] = (float) returning;
            }
        }

        private void retune(double frequency, double lip) {
            lastFrequency = frequency;
            lastLip = lip;
            lastPressure = steadyPressure;
            double tuned = frequency * Math.pow(2, -sharpness(frequency, steadyPressure) / 1200);
            double omega = 2 * Math.PI * tuned / SoundFormat.SAMPLE_RATE;
            pole = Math.exp(-2 * Math.PI * LOSS_HARMONICS * tuned / SoundFormat.SAMPLE_RATE);
            double lowpassDelay = Math.atan2(pole * Math.sin(omega), 1 - pole * Math.cos(omega)) / omega;
            delay = Math.max(4, Math.min(LINE - 4, SoundFormat.SAMPLE_RATE / tuned - lowpassDelay));
            double lipOmega = omega * lip;
            double radius = Math.max(0.5, 1 - lipOmega / (2 * LIP_Q));
            feedback1 = -2 * radius * Math.cos(lipOmega);
            feedback2 = radius * radius;
            gain = LIP_GAIN * (1 - radius) * 2 * Math.sin(lipOmega);
        }

        private double lips(double x) {
            double y = gain * x - feedback1 * lipOut1 - feedback2 * lipOut2;
            lipOut2 = lipOut1;
            lipOut1 = SoundMath.flush((float) y);
            return lipOut1;
        }

        private float read(double delay) {
            int whole = (int) delay;
            double x = delay - whole;
            float before = at(whole - 1);
            float here = at(whole);
            float next = at(whole + 1);
            float after = at(whole + 2);
            double first = -x * (x - 1) * (x - 2) / 6;
            double second = (x + 1) * (x - 1) * (x - 2) / 2;
            double third = -(x + 1) * x * (x - 2) / 2;
            double fourth = (x + 1) * x * (x - 1) / 6;
            return (float) (first * before + second * here + third * next + fourth * after);
        }

        private float at(int delay) {
            int index = write - delay;
            return bore[index < 0 ? index + LINE : index];
        }
    }
}
