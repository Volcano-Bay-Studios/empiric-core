package xyz.volcanobay.empiric.core.sound.music;

import java.util.Collection;
import java.util.List;

/** Writes music one bar at a time, shortly before that bar plays, so it can react to game state. */
@FunctionalInterface
public interface MusicComposition {

    /** Writes the notes of the next bar. The same bar number, seed and state should write the same notes. */
    void compose(MusicBar bar);

    /**
     * How a mixer channel sounds at a beat of playback.
     *
     * @param sequencer gives the current game states
     */
    default MusicMix mix(String channel, double beat, MusicSequencer<?> sequencer) {
        return MusicMix.FLAT;
    }

    /** The ids of the tracks this piece mixes separately. */
    default Collection<String> channels() {
        return List.of();
    }

    /**
     * Reports the current value of every keyframed effect setting on a track.
     *
     * @param channel the track's id
     * @param beat the current beat
     */
    default void automateEffects(String channel, double beat, MusicSequencer<?> sequencer, EffectSink sink) {
    }

    /** Receives keyframed effect settings. */
    interface EffectSink {

        /**
         * @param effect the effect's place in the track's chain, or -1 for a send
         * @param param the setting's key, or the receiving track's id for a send
         */
        void set(int effect, String param, float value);
    }
}
