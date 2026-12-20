package xyz.volcanobay.empiric.core.sound;

/**
 * Turns a bus down when its combined level goes over a threshold. It runs once per block and doesn't allocate.
 */
final class SoundBusCompressor {

    private static final double BLOCK_SECONDS = SoundFormat.BLOCK_SIZE / (double) SoundFormat.SAMPLE_RATE;
    private static final float SILENCE = 1e-6f;

    private double threshold;
    private double slope;
    private double attack = 1;
    private double release = 1;
    private double reductionDb;

    void configure(SoundBusSettings settings) {
        threshold = settings.threshold();
        slope = settings.ratio() > 1 ? 1 - 1 / settings.ratio() : 0;
        attack = coefficient(settings.attack());
        release = coefficient(settings.release());
        if (threshold >= 0 || slope == 0) {
            reductionDb = 0;
        }
    }

    private static double coefficient(double seconds) {
        return seconds <= 0 ? 1 : 1 - StrictMath.exp(-BLOCK_SECONDS / seconds);
    }

    /**
     * Takes the bus's level for the block just rendered.
     *
     * @return the gain to apply to the next block
     */
    float update(float level) {
        if (threshold >= 0 || slope == 0) {
            return 1;
        }
        double levelDb = 20 * StrictMath.log10(Math.max(SILENCE, level));
        double over = levelDb - threshold;
        double target = over > 0 ? over * slope : 0;
        reductionDb += (target - reductionDb) * (target > reductionDb ? attack : release);
        return (float) StrictMath.pow(10, -reductionDb / 20);
    }

    /** How many decibels the bus is being turned down right now. */
    double reductionDb() {
        return reductionDb;
    }
}
