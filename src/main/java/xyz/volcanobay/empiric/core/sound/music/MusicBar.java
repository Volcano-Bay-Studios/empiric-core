package xyz.volcanobay.empiric.core.sound.music;

import xyz.volcanobay.empiric.core.sound.SoundRandom;

import java.util.List;

/** The bar a {@link MusicComposition} is writing. Beats given here count from the start of this bar. */
public final class MusicBar {

    private final MusicSequencer<?> sequencer;
    private final long index;
    private final double startBeat;
    private final SoundRandom random;

    MusicBar(MusicSequencer<?> sequencer, long index, double startBeat, SoundRandom random) {
        this.sequencer = sequencer;
        this.index = index;
        this.startBeat = startBeat;
        this.random = random;
    }

    /** Which bar this is, from 0. */
    public long index() {
        return index;
    }

    /** How many beats a bar has. */
    public int beats() {
        return sequencer.beatsPerBar();
    }

    /** Randomness decided only by the piece's seed and this bar's number. */
    public SoundRandom random() {
        return random;
    }

    /** A game state value set with {@link MusicSequencer#setState}, or the fallback. */
    public float state(String name, float fallback) {
        return sequencer.state(name, fallback);
    }

    /** The beats per minute at the start of this bar. */
    public double tempo() {
        return sequencer.clock().tempoAt(startBeat);
    }

    /** Changes the tempo from the start of this bar. */
    public void setTempo(double bpm) {
        sequencer.clock().setTempo(startBeat, bpm);
    }

    /**
     * Writes a note.
     *
     * @param instrument the id of a sound definition with a {@code frequency} input
     * @param beat when it starts, in beats from the start of this bar
     * @param length how many beats it is held
     * @param note the note number, see {@link Pitch}
     * @param velocity how hard it is played, from 0 to 1
     */
    public void note(String instrument, double beat, double length, double note, float velocity) {
        sequencer.schedule("", instrument, startBeat + beat, length, note, velocity);
    }

    /**
     * Writes a note that belongs to a mixer channel, so it follows that channel's {@link MusicComposition#mix}.
     *
     * @param channel the channel's name
     */
    public void channelNote(String channel, String instrument, double beat, double length, double note, float velocity) {
        sequencer.schedule(channel, instrument, startBeat + beat, length, note, velocity);
    }

    /**
     * Part of a recording played at its own speed on a track, whatever the tempo. Beats may fall outside the bar.
     *
     * @param channel the track's id
     * @param recording the recording's id in {@link xyz.volcanobay.empiric.core.sound.SoundSamples}
     * @param origin where the recording's first sample falls
     * @param start where it starts sounding
     * @param end where it stops sounding
     * @param from where its placement begins, which its fade in counts from
     * @param to where its placement ends, which its fade out reaches
     * @param fadeIn how many beats it fades in over from {@code from}
     * @param fadeOut how many beats it fades out over before {@code to}
     * @param gain how loud it plays, where 1 is the recording's own level
     */
    public record AudioPart(String channel, String recording, double origin, double start, double end, double from, double to, double fadeIn, double fadeOut, float gain) {

        AudioPart shifted(double beats) {
            return new AudioPart(channel, recording, origin + beats, start + beats, end + beats, from + beats, to + beats, fadeIn, fadeOut, gain);
        }
    }

    /** Plays part of a recording, with beats counted from the start of this bar. */
    public void audio(AudioPart part) {
        sequencer.scheduleAudio(part.shifted(startBeat));
    }

    /** Writes several notes that start together. */
    public void chord(String instrument, double beat, double length, List<Integer> notes, float velocity) {
        for (int note : notes) {
            note(instrument, beat, length, note, velocity);
        }
    }
}
