package xyz.volcanobay.empiric.core.sound.fx;

import xyz.volcanobay.empiric.core.sound.SoundFormat;

/**
 * Keeps a stereo mix under a ceiling without clipping. It looks a few milliseconds ahead, so it can turn down smoothly
 * before a peak arrives, and then eases back up.
 */
final class Limiter {

    private static final int LOOKAHEAD = 96;
    /** How many samples later the mix comes out. */
    static final int LATENCY = LOOKAHEAD - 1;
    private static final float CEILING = 0.97f;
    private static final float RELEASE = (float) Math.exp(-1 / (0.08 * SoundFormat.SAMPLE_RATE));

    private final float[] delayLeft = new float[LOOKAHEAD];
    private final float[] delayRight = new float[LOOKAHEAD];
    private final float[] wanted = new float[LOOKAHEAD];
    private final float[] smoothing = new float[LOOKAHEAD];
    private int at;
    private int smoothAt;
    private int sinceLowest;
    private float lowest = 1;
    private float released = 1;
    private double sum = LOOKAHEAD;

    Limiter() {
        java.util.Arrays.fill(wanted, 1);
        java.util.Arrays.fill(smoothing, 1);
    }

    private float lowestWanted(float next) {
        if (next <= lowest) {
            lowest = next;
            sinceLowest = 0;
            return lowest;
        }
        sinceLowest++;
        if (sinceLowest >= LOOKAHEAD) {
            lowest = 1;
            sinceLowest = 0;
            for (int i = 0; i < LOOKAHEAD; i++) {
                int age = at >= i ? at - i : at - i + LOOKAHEAD;
                if (wanted[age] < lowest) {
                    lowest = wanted[age];
                    sinceLowest = i;
                }
            }
        }
        return lowest;
    }

    void process(float[] left, float[] right, int count) {
        for (int i = 0; i < count; i++) {
            float inLeft = left[i];
            float inRight = right[i];
            float peak = Math.max(Math.abs(inLeft), Math.abs(inRight));
            float need = peak > CEILING ? CEILING / peak : 1;
            wanted[at] = need;
            float held = lowestWanted(need);
            released = held < released ? held : held + (released - held) * RELEASE;
            sum += released - smoothing[smoothAt];
            smoothing[smoothAt] = released;
            smoothAt = smoothAt + 1 == LOOKAHEAD ? 0 : smoothAt + 1;
            float gain = (float) Math.min(1, sum / LOOKAHEAD);
            delayLeft[at] = inLeft;
            delayRight[at] = inRight;
            at = at + 1 == LOOKAHEAD ? 0 : at + 1;
            left[i] = delayLeft[at] * gain;
            right[i] = delayRight[at] * gain;
        }
    }
}
