package xyz.volcanobay.empiric.core.sound.music;

import xyz.volcanobay.empiric.core.sound.SoundDefinition;

/**
 * Where a {@link MusicSequencer} sends its notes.
 *
 * @param <V> the backend's playing voice
 */
public interface MusicBackend<V> {

    /** The sample position being reached now, which notes are scheduled against. */
    long position();

    /**
     * Starts a note.
     *
     * @param frequency the pitch in hertz, for the definition's {@code frequency} input
     * @param velocity how hard the note is played from 0 to 1, for its {@code velocity} input if it has one
     * @param sample the position the note starts at
     * @param length how many samples until it releases
     * @return the voice, or null if it couldn't start
     */
    V start(SoundDefinition definition, long seed, float frequency, float velocity, long sample, long length);

    /**
     * Starts a note that belongs to a track, for backends that process tracks separately.
     *
     * @param channel the track's id, or empty if it has none
     */
    default V start(String channel, SoundDefinition definition, long seed, float frequency, float velocity, long sample, long length) {
        return start(definition, seed, frequency, velocity, sample, length);
    }

    /** Applies a track's current mix to the track as a whole. Backends without tracks ignore it. */
    default void channelMix(String channel, MusicMix mix) {
    }

    /** Applies a keyframed setting to one effect of a track. Backends without effects ignore it. */
    default void channelEffect(String channel, int effect, String param, float value) {
    }

    /** Releases a voice earlier than its length, at a sample position. */
    void release(V voice, long sample);

    /**
     * Carries a held note on into the next note of a slur, for sounds that are {@link SoundDefinition#legato}. At
     * {@code sample} the voice takes the new pitch and velocity, and it now releases at {@code end}.
     *
     * @return false if the backend can't slur or the voice has already released, so the note starts a voice of its own
     */
    default boolean slur(V voice, float frequency, float velocity, long sample, long end) {
        return false;
    }

    /** Applies a track's current mix to a playing voice. Backends without mixing ignore it. */
    default void mix(V voice, MusicMix mix) {
    }

    /** Starts an audio clip on a track. Backends without audio clips ignore it. */
    default void startAudio(AudioCue cue) {
    }

    /** Stops the audio clips one owner started, quickly fading them from a sample position. */
    default void stopAudio(Object owner, long sample) {
    }
}
