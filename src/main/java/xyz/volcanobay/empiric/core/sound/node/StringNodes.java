package xyz.volcanobay.empiric.core.sound.node;

import xyz.volcanobay.empiric.core.sound.SoundFormat;
import xyz.volcanobay.empiric.core.sound.SoundNode;
import xyz.volcanobay.empiric.core.sound.SoundNodeRegistry;
import xyz.volcanobay.empiric.core.sound.SoundNodeType;
import xyz.volcanobay.empiric.core.sound.SoundRandom;

/**
 * Strings simulated as waves travelling along them, so their tone comes from physics instead of filtered waveforms.
 */
final class StringNodes {

    private static final double LOWEST = 30;
    private static final double HIGHEST = 4000;
    private static final int LINE = (int) Math.ceil(SoundFormat.SAMPLE_RATE / LOWEST) + 8;
    private static final double MIN_BRIDGE_DELAY = 2;
    private static final float MAX_BOW_SPEED = 0.25f;
    private static final float CONTACT = 1e-3f;
    private static final double OVERTONE_WEIGHT = 2;

    private StringNodes() {
    }

    static void register(SoundNodeRegistry registry) {
        registry.register(SoundNodeType.of("empiric:bowed_string", (params, random) -> new BowedStringNode(random))
                .input("frequency", 440).input("speed", 0.5f).input("force", 0.5f).input("position", 0.12f)
                .input("decay", 1).input("brightness", 0.5f).input("noise", 0.03f).input("stiffness", 0).input("roughness", 0).input("excite", 0)
                .memory(params -> 2 * LINE));
    }

    /**
     * A string driven by a bow. The bow sticks to the string and slips off it hundreds of times a second, which is what
     * makes a bowed note buzz and speak the way it does. Two travelling waves meet at the bow, one from the bridge side
     * and one from the nut side, and the friction between bow and string decides how much the bow adds to them.
     *
     * <p>The inputs are {@code frequency} in Hz, {@code speed} of the bow from 0 to 1, {@code force} pressing the bow into
     * the string from 0 to 1 (0 lifts it off), {@code position} of the bow as a fraction of the string from the
     * bridge, {@code decay} in seconds for a free string to fall silent, {@code brightness} from 0 to 1 for how much
     * high sound the string keeps, {@code noise} for the hiss of rosin on the bow, {@code stiffness} from 0 to 1 for
     * how much a stiff string pulls its upper overtones sharp, and {@code roughness} from 0 to 1 for how unevenly the
     * bow hairs grip, which makes each vibration slightly different from the last. {@code excite} pushes the string
     * directly at the bow point, so a short pulse plucks it for pizzicato. The output is the vibration passed
     * to the bridge, before any instrument body colours it.
     */
    private static final class BowedStringNode extends SoundNode {

        private final float[] neck = new float[LINE];
        private final float[] bridge = new float[LINE];
        private final SoundRandom random;
        private int write;
        private float filtered;
        private float hiss;
        private float grip;
        private float firstIn;
        private float firstOut;
        private float secondIn;
        private float secondOut;

        private BowedStringNode(SoundRandom random) {
            this.random = random;
        }

        @Override
        public void process(float[][] in, float[][] out, int count) {
            for (int i = 0; i < count; i++) {
                double frequency = Math.max(LOWEST, Math.min(HIGHEST, in[0][i]));
                double pole = 0.02 + 0.55 * (1 - clamp(in[5][i]));
                double omega = 2 * Math.PI * frequency / SoundFormat.SAMPLE_RATE;
                double filterDelay = Math.atan2(pole * Math.sin(omega), 1 - pole * Math.cos(omega)) / omega;
                double stiff = -0.5 * clamp(in[7][i]);
                double loop = SoundFormat.SAMPLE_RATE / frequency - filterDelay - 2 * allpassDelay(stiff, Math.min(Math.PI * 0.9, omega * OVERTONE_WEIGHT));
                double bridgeDelay = Math.max(MIN_BRIDGE_DELAY, loop * Math.max(0.01, Math.min(0.5, in[3][i])));
                double neckDelay = Math.max(MIN_BRIDGE_DELAY, loop - bridgeDelay);
                double loss = Math.min(0.9995, Math.pow(10, -3 / (Math.max(0.01, in[4][i]) * frequency)));

                float bridgeOut = read(bridge, bridgeDelay);
                float neckOut = read(neck, neckDelay);
                filtered = SoundMath.flush((float) ((1 - pole) * bridgeOut + pole * filtered));
                float bridgeReflection = disperse((float) (-loss * filtered), (float) stiff);
                float nutReflection = -neckOut;
                float stringSpeed = bridgeReflection + nutReflection;

                float added = 0;
                float force = clamp(in[2][i]);
                if (force > CONTACT) {
                    hiss += 0.3f * (random.nextBipolar() - hiss);
                    float bow = Math.max(0, in[1][i]) * MAX_BOW_SPEED * (1 + in[6][i] * hiss);
                    grip += 0.05f * (random.nextBipolar() - grip);
                    float slip = bow - stringSpeed;
                    added = slip * friction(slip, (5 - 4 * force) * (1 + 1.5f * clamp(in[8][i]) * grip));
                }
                added += in[9][i];
                neck[write] = SoundMath.flush(bridgeReflection + added);
                bridge[write] = SoundMath.flush(nutReflection + added);
                write = write + 1 == LINE ? 0 : write + 1;
                out[0][i] = bridgeOut;
            }
        }

        /** Delays high sound slightly less than low sound, the way waves on a stiff string travel faster. */
        private float disperse(float x, float coefficient) {
            if (coefficient == 0) {
                return x;
            }
            float first = coefficient * x + firstIn - coefficient * firstOut;
            firstIn = x;
            firstOut = SoundMath.flush(first);
            float second = coefficient * firstOut + secondIn - coefficient * secondOut;
            secondIn = firstOut;
            secondOut = SoundMath.flush(second);
            return secondOut;
        }

        /** How many samples one stage of {@link #disperse} delays a frequency, so the string stays in tune. */
        private static double allpassDelay(double coefficient, double omega) {
            if (coefficient == 0) {
                return 0;
            }
            double sine = Math.sin(omega);
            double cosine = Math.cos(omega);
            double phase = Math.atan2(-sine, coefficient + cosine) - Math.atan2(-coefficient * sine, 1 + coefficient * cosine);
            return -phase / omega;
        }

        /** How strongly the bow grips the string at a slip speed. A steeper slope means a lighter bow. */
        private static float friction(float slip, float slope) {
            float grip = (float) Math.pow(Math.abs(slip * slope + 0.001f) + 0.75f, -4);
            return Math.min(1, grip);
        }

        /** Reads a delay line between samples, smoothly enough that pitch can glide for vibrato. */
        private float read(float[] line, double delay) {
            int whole = (int) delay;
            double x = delay - whole;
            float before = at(line, whole - 1);
            float here = at(line, whole);
            float next = at(line, whole + 1);
            float after = at(line, whole + 2);
            double first = -x * (x - 1) * (x - 2) / 6;
            double second = (x + 1) * (x - 1) * (x - 2) / 2;
            double third = -(x + 1) * x * (x - 2) / 2;
            double fourth = (x + 1) * x * (x - 1) / 6;
            return (float) (first * before + second * here + third * next + fourth * after);
        }

        private float at(float[] line, int delay) {
            int index = write - delay;
            return line[index < 0 ? index + LINE : index];
        }

        private static float clamp(float value) {
            return Math.max(0, Math.min(1, value));
        }
    }
}
