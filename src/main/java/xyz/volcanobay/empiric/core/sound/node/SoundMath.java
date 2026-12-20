package xyz.volcanobay.empiric.core.sound.node;

import xyz.volcanobay.empiric.core.sound.SoundFormat;

final class SoundMath {

    static final float NYQUIST = SoundFormat.SAMPLE_RATE * 0.49f;
    private static final int TABLE_SIZE = 4096;
    private static final float[] SINE = new float[TABLE_SIZE + 1];

    static {
        for (int i = 0; i <= TABLE_SIZE; i++) {
            SINE[i] = (float) StrictMath.sin(2 * StrictMath.PI * i / TABLE_SIZE);
        }
    }

    private SoundMath() {
    }

    static float sine(double phase) {
        double wrapped = phase - Math.floor(phase);
        double position = wrapped * TABLE_SIZE;
        int index = (int) position;
        if (index >= TABLE_SIZE) {
            return SINE[0];
        }
        float fraction = (float) (position - index);
        return SINE[index] + (SINE[index + 1] - SINE[index]) * fraction;
    }

    static float clampFrequency(float frequency) {
        return Math.max(1, Math.min(NYQUIST, frequency));
    }

    static float flush(float value) {
        return Math.abs(value) < 1e-15f ? 0 : value;
    }

    static int samples(double seconds) {
        return Math.max(1, (int) Math.round(seconds * SoundFormat.SAMPLE_RATE));
    }
}
