package xyz.volcanobay.empiric.core.sound;

/** The fixed audio format used by the sound engine. */
public final class SoundFormat {

    /** Samples per second. */
    public static final int SAMPLE_RATE = 48000;
    /** The most samples a node is asked to process in one call. Calls can be shorter. */
    public static final int BLOCK_SIZE = 512;

    private SoundFormat() {
    }
}
