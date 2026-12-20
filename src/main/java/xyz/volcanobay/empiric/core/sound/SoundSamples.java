package xyz.volcanobay.empiric.core.sound;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * The recordings that sample nodes and audio clips can play, by id. Sample nodes play a mono copy at
 * {@link SoundFormat#SAMPLE_RATE}. Audio clips play both channels, from {@link #stereo}. No array may be changed once
 * it is here. Safe to use from any thread.
 */
public final class SoundSamples {

    private static volatile Map<String, float[]> samples = Map.of();
    private static volatile Map<String, float[][]> recordings = Map.of();

    private SoundSamples() {
    }

    /** Replaces every recording with mono ones. Voices already playing keep the audio they started with. */
    public static void replace(Map<String, float[]> loaded) {
        replace(loaded, Map.of());
    }

    /**
     * Replaces every recording. Voices and audio clips already playing keep the audio they started with.
     *
     * @param mono recordings sample nodes can play, mixed down to one channel
     * @param stereo recordings audio clips can play, each as a left and a right channel of the same length. A mono
     *               recording without one here plays the same audio on both sides.
     */
    public static void replace(Map<String, float[]> mono, Map<String, float[][]> stereo) {
        samples = Map.copyOf(mono);
        recordings = Map.copyOf(stereo);
    }

    /** The mono recording with this id, or null. */
    public static float[] get(String id) {
        return samples.get(id);
    }

    /** The ids of every recording sample nodes can play. */
    public static Set<String> ids() {
        return samples.keySet();
    }

    /**
     * A recording's left and right channels for an audio clip, or null if it isn't loaded.
     *
     * @return two arrays of the same length, which may be the same array for a mono recording
     */
    public static float[][] stereo(String id) {
        float[][] found = recordings.get(id);
        if (found != null) {
            return found;
        }
        float[] mono = samples.get(id);
        return mono == null ? null : new float[][]{mono, mono};
    }

    /** The ids of every recording an audio clip can play. */
    public static Set<String> recordingIds() {
        Set<String> ids = new HashSet<>(samples.keySet());
        ids.addAll(recordings.keySet());
        return ids;
    }

    /** How long a recording lasts in seconds, or 0 if it isn't loaded. */
    public static double seconds(String id) {
        float[][] found = stereo(id);
        return found == null ? 0 : found[0].length / (double) SoundFormat.SAMPLE_RATE;
    }

    /**
     * Converts decoded audio to the engine's format by averaging its channels and resampling.
     *
     * @param interleaved samples with one value per channel per frame
     * @param channels how many channels the audio has, from 1
     * @param sampleRate the audio's sample rate in Hz
     * @return a new mono array at {@link SoundFormat#SAMPLE_RATE}
     */
    public static float[] convert(float[] interleaved, int channels, float sampleRate) {
        int frames = interleaved.length / channels;
        float[] mono = new float[frames];
        for (int frame = 0; frame < frames; frame++) {
            float sum = 0;
            for (int channel = 0; channel < channels; channel++) {
                sum += interleaved[frame * channels + channel];
            }
            mono[frame] = sum / channels;
        }
        return resample(mono, sampleRate);
    }

    /**
     * Converts decoded audio to the engine's format, keeping its left and right sides. Audio with one channel uses it
     * for both sides, and audio with more than two keeps the first two.
     *
     * @param interleaved samples with one value per channel per frame
     * @param channels how many channels the audio has, from 1
     * @param sampleRate the audio's sample rate in Hz
     * @return the left and right channels at {@link SoundFormat#SAMPLE_RATE}, the same array twice for mono audio
     */
    public static float[][] convertStereo(float[] interleaved, int channels, float sampleRate) {
        if (channels == 1) {
            float[] mono = resample(interleaved, sampleRate);
            return new float[][]{mono, mono};
        }
        return new float[][]{resample(channel(interleaved, channels, 0), sampleRate), resample(channel(interleaved, channels, 1), sampleRate)};
    }

    /** Mixes a left and right channel down to one. */
    public static float[] mixDown(float[][] stereo) {
        if (stereo[0] == stereo[1]) {
            return stereo[0];
        }
        float[] mono = new float[stereo[0].length];
        for (int i = 0; i < mono.length; i++) {
            mono[i] = (stereo[0][i] + stereo[1][i]) * 0.5f;
        }
        return mono;
    }

    private static float[] channel(float[] interleaved, int channels, int index) {
        int frames = interleaved.length / channels;
        float[] out = new float[frames];
        for (int frame = 0; frame < frames; frame++) {
            out[frame] = interleaved[frame * channels + index];
        }
        return out;
    }

    private static float[] resample(float[] mono, float sampleRate) {
        int frames = mono.length;
        if (sampleRate == SoundFormat.SAMPLE_RATE || frames == 0) {
            return mono;
        }
        double step = sampleRate / (double) SoundFormat.SAMPLE_RATE;
        int length = (int) Math.floor((frames - 1) / step) + 1;
        float[] resampled = new float[length];
        for (int i = 0; i < length; i++) {
            double position = i * step;
            int index = (int) position;
            int next = Math.min(frames - 1, index + 1);
            float fraction = (float) (position - index);
            resampled[i] = mono[index] + (mono[next] - mono[index]) * fraction;
        }
        return resampled;
    }
}
