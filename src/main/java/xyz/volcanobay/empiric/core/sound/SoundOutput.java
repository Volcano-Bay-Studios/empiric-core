package xyz.volcanobay.empiric.core.sound;

/** Where a {@link SoundVoiceManager} sends rendered voices. Every method is called on the audio thread. */
public interface SoundOutput {

    /** Reserves a playback channel for a voice. Returns false if none is free, and the voice stays silent for now. */
    boolean acquire(ManagedVoice voice);

    /** Receives the next samples of a voice that holds a channel. The array is reused, so copy what you keep. */
    void submit(ManagedVoice voice, float[] samples, int count);

    /** Frees a voice's channel. Samples already submitted should still play out. */
    void release(ManagedVoice voice);
}
