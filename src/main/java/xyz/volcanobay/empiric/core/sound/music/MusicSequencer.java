package xyz.volcanobay.empiric.core.sound.music;

import xyz.volcanobay.empiric.core.sound.SoundDefinition;
import xyz.volcanobay.empiric.core.sound.SoundRandom;
import xyz.volcanobay.empiric.core.sound.SoundSamples;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.function.Function;

/**
 * Plays a {@link MusicComposition}. Each {@link #pump} writes the bars and starts the notes that fall within the
 * lookahead, so notes land on exact samples however unevenly it is called. With the same seed and state the notes are
 * identical.
 *
 * <p>Each instrument has a polyphony limit. A new note past the limit releases that instrument's oldest note, which
 * also makes a limit of 1 play like a monophonic bass or lead.
 *
 * <p>On a {@link SoundDefinition#legato legato} sound, a note that starts while an earlier note on the same track is
 * still held carries that note on instead of starting a new one, like a slur on a violin. Notes that start together,
 * such as a chord, still play separately. Not thread-safe.
 *
 * @param <V> the backend's playing voice
 */
public final class MusicSequencer<V> {

    /** How many notes an instrument holds at once unless {@link #polyphony} changes it. */
    public static final int DEFAULT_POLYPHONY = 16;
    private static final long SEED_MIX = 0x9E3779B97F4A7C15L;

    private final MusicBackend<V> backend;
    private final MusicClock clock;
    private MusicComposition composition;
    private final Function<String, SoundDefinition> instruments;
    private final long seed;
    private final int beatsPerBar;
    private final long lookahead;
    private final long lateLimit;
    private final PriorityQueue<PendingNote> pending = new PriorityQueue<>();
    private final Map<String, Deque<HeldNote<V>>> held = new HashMap<>();
    private final Map<String, Integer> polyphony = new HashMap<>();
    private final Map<String, Float> states = new HashMap<>();
    private final Map<String, MusicMix> mixes = new HashMap<>();
    private final List<MusicBar.AudioPart> pendingAudio = new ArrayList<>();
    private long nextBar;
    private long nextSequence;
    private long dropped;

    private record PendingNote(double beat, long sequence, String channel, String instrument, double length, double note, float velocity) implements Comparable<PendingNote> {

        @Override
        public int compareTo(PendingNote other) {
            int order = Double.compare(beat, other.beat);
            return order != 0 ? order : Long.compare(sequence, other.sequence);
        }
    }

    private record HeldNote<V>(V voice, long start, long end, String channel) {
    }

    /**
     * @param instruments finds a definition by id, returning null for an unknown id
     * @param seed decides the piece's randomness
     * @param beatsPerBar how many beats each bar has
     * @param lookahead how many samples ahead of the backend notes are started
     * @param lateLimit a note more than this many samples late is dropped rather than played out of time
     */
    public MusicSequencer(MusicBackend<V> backend, MusicClock clock, MusicComposition composition, Function<String, SoundDefinition> instruments,
                          long seed, int beatsPerBar, long lookahead, long lateLimit) {
        if (beatsPerBar <= 0) {
            throw new IllegalArgumentException("A bar needs at least one beat");
        }
        this.backend = backend;
        this.clock = clock;
        this.composition = composition;
        this.instruments = instruments;
        this.seed = seed;
        this.beatsPerBar = beatsPerBar;
        this.lookahead = lookahead;
        this.lateLimit = lateLimit;
    }

    /** The clock this piece follows. */
    public MusicClock clock() {
        return clock;
    }

    public int beatsPerBar() {
        return beatsPerBar;
    }

    /** Replaces what writes the music, from the next bar not yet written. */
    public void setComposition(MusicComposition composition) {
        this.composition = composition;
    }

    /** How many notes were dropped for arriving too late. */
    public long droppedNotes() {
        return dropped;
    }

    /** Sets a game state value that the composition can read when it writes its next bar. */
    public void setState(String name, float value) {
        states.put(name, value);
    }

    /** A value from {@link #setState}, or the fallback. */
    public float state(String name, float fallback) {
        return states.getOrDefault(name, fallback);
    }

    /** Sets how many notes an instrument can hold at once, from 1. */
    public void polyphony(String instrument, int notes) {
        polyphony.put(instrument, Math.max(1, notes));
    }

    void schedule(String channel, String instrument, double beat, double length, double note, float velocity) {
        pending.add(new PendingNote(beat, nextSequence++, channel, instrument, Math.max(0, length), note, Math.max(0, Math.min(1, velocity))));
    }

    void scheduleAudio(MusicBar.AudioPart part) {
        if (part.end() > part.start()) {
            pendingAudio.add(part);
        }
    }

    /** Writes the bars and starts the notes that are now within the lookahead. */
    public void pump() {
        long now = backend.position();
        long horizon = now + lookahead;
        while (clock.sampleAt(nextBar * (double) beatsPerBar) <= horizon) {
            double start = nextBar * (double) beatsPerBar;
            composition.compose(new MusicBar(this, nextBar, start, new SoundRandom(seed + (nextBar + 1) * SEED_MIX)));
            nextBar++;
        }
        PendingNote next = pending.peek();
        while (next != null && clock.sampleAt(next.beat()) <= horizon) {
            pending.poll();
            start(next, now);
            next = pending.peek();
        }
        Iterator<MusicBar.AudioPart> audio = pendingAudio.iterator();
        while (audio.hasNext()) {
            MusicBar.AudioPart cue = audio.next();
            if (clock.sampleAt(cue.start()) <= horizon) {
                audio.remove();
                startAudio(cue);
            }
        }
        updateMixes(now);
    }

    private void updateMixes(long now) {
        mixes.clear();
        double beat = clock.beatAt(now);
        for (String channel : composition.channels()) {
            MusicMix mix = composition.mix(channel, beat, this);
            mixes.put(channel, mix);
            backend.channelMix(channel, mix);
            composition.automateEffects(channel, beat, this, (effect, param, value) -> backend.channelEffect(channel, effect, param, value));
        }
        for (Deque<HeldNote<V>> notes : held.values()) {
            for (HeldNote<V> note : notes) {
                if (!note.channel().isEmpty() && note.end() > now) {
                    MusicMix mix = mixes.get(note.channel());
                    if (mix == null) {
                        mix = composition.mix(note.channel(), beat, this);
                        mixes.put(note.channel(), mix);
                    }
                    backend.mix(note.voice(), mix);
                }
            }
        }
    }

    private void start(PendingNote note, long now) {
        long sample = clock.sampleAt(note.beat());
        SoundDefinition definition = instruments.apply(note.instrument());
        if (definition == null || definition.inputIndex("frequency") < 0) {
            return;
        }
        if (sample < now - lateLimit) {
            dropped++;
            return;
        }
        long end = clock.sampleAt(note.beat() + note.length());
        Deque<HeldNote<V>> notes = held.computeIfAbsent(note.instrument(), id -> new ArrayDeque<>());
        List<HeldNote<V>> sounding = new ArrayList<>(notes.size());
        for (HeldNote<V> existing : notes) {
            if (existing.end() > sample) {
                sounding.add(existing);
            }
        }
        notes.clear();
        notes.addAll(sounding);
        if (definition.legato() && slur(notes, note, sample, end)) {
            return;
        }
        int limit = polyphony.getOrDefault(note.instrument(), DEFAULT_POLYPHONY);
        while (notes.size() >= limit) {
            backend.release(notes.removeFirst().voice(), sample);
        }
        long noteSeed = seed ^ (note.sequence() + 1) * SEED_MIX;
        V voice = backend.start(note.channel(), definition, noteSeed, (float) Pitch.frequency(note.note()), note.velocity(), sample, Math.max(1, end - sample));
        if (voice != null) {
            if (!note.channel().isEmpty()) {
                backend.mix(voice, composition.mix(note.channel(), note.beat(), this));
            }
            notes.addLast(new HeldNote<>(voice, sample, end, note.channel()));
        }
    }

    /** Carries the latest earlier note on this track into this one, returning false if there is none to carry on. */
    private boolean slur(Deque<HeldNote<V>> notes, PendingNote note, long sample, long end) {
        HeldNote<V> previous = null;
        for (HeldNote<V> existing : notes) {
            if (existing.channel().equals(note.channel()) && existing.start() < sample && (previous == null || existing.start() > previous.start())) {
                previous = existing;
            }
        }
        if (previous == null || !backend.slur(previous.voice(), (float) Pitch.frequency(note.note()), note.velocity(), sample, Math.max(sample + 1, end))) {
            return false;
        }
        notes.remove(previous);
        notes.addLast(new HeldNote<>(previous.voice(), sample, end, note.channel()));
        return true;
    }

    private void startAudio(MusicBar.AudioPart part) {
        float[][] recording = SoundSamples.stereo(part.recording());
        if (recording == null) {
            return;
        }
        long from = clock.sampleAt(part.from());
        long to = clock.sampleAt(part.to());
        backend.startAudio(new AudioCue(this, part.channel(), recording[0], recording[1], part.gain(), clock.sampleAt(part.origin()), clock.sampleAt(part.start()),
                clock.sampleAt(part.end()), from, clock.sampleAt(part.from() + part.fadeIn()), clock.sampleAt(part.to() - part.fadeOut()), to));
    }

    /** Stops the piece, releasing every note, fading out its audio clips and forgetting what hasn't started yet. */
    public void stop() {
        pending.clear();
        pendingAudio.clear();
        long now = backend.position();
        backend.stopAudio(this, now);
        for (Deque<HeldNote<V>> notes : held.values()) {
            for (HeldNote<V> note : notes) {
                backend.release(note.voice(), now);
            }
            notes.clear();
        }
    }
}
