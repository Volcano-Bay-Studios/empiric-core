package xyz.volcanobay.empiric.core.sound.fx;

/**
 * Processes a block of stereo audio in place. Effects are created on any thread and then run on the audio thread, so
 * {@link #process} must not allocate.
 */
public interface AudioEffect {

    /** Changes a setting. Unknown names are ignored. */
    void set(String param, float value);

    /**
     * Replaces the first {@code count} samples of each channel with the processed result.
     *
     * @param count at most one block of samples
     */
    void process(float[] left, float[] right, int count);
}
