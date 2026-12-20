package xyz.volcanobay.empiric.core.sound;

import java.util.Arrays;
import java.util.PriorityQueue;

/**
 * Plays voices and applies timed events at exact sample positions. The same definitions, seeds and events always give
 * bit-identical output, however the render calls are split up.
 *
 * <p>Not thread-safe. An event scheduled for a position already rendered applies at the current position. Events at
 * the same position apply in the order they were scheduled. {@link #render} doesn't allocate.
 */
public final class SoundEngine {

    private final PriorityQueue<Event> events = new PriorityQueue<>();
    private SoundVoice[] active = new SoundVoice[16];
    private int activeCount;
    private int reserved;
    private long position;
    private long nextSequence;

    /** The next sample position to be rendered. */
    public long position() {
        return position;
    }

    public int activeVoices() {
        return activeCount;
    }

    /**
     * Schedules a new voice. Inputs set on it before {@code sample} are its starting values and aren't smoothed.
     *
     * @param seed decides all of the voice's randomness
     * @param sample the position the voice starts at
     */
    public SoundVoice play(SoundDefinition definition, long seed, long sample) {
        SoundVoice voice = new SoundVoice(definition, seed);
        reserved++;
        if (reserved > active.length) {
            active = Arrays.copyOf(active, Math.max(reserved, active.length * 2));
        }
        schedule(Event.Kind.START, voice, 0, 0, sample);
        return voice;
    }

    /**
     * Changes an input at a sample position. The value is clamped to the input's range and NaN is ignored.
     *
     * @throws IllegalArgumentException if the definition has no such input
     */
    public void set(SoundVoice voice, String input, float value, long sample) {
        int index = voice.definition().inputIndex(input);
        if (index < 0) {
            throw new IllegalArgumentException("Sound has no input " + input);
        }
        set(voice, index, value, sample);
    }

    public void set(SoundVoice voice, int input, float value, long sample) {
        schedule(Event.Kind.SET, voice, input, value, sample);
    }

    /** Releases a voice at a sample position. Its envelopes play out, or it fades quickly if it has none. */
    public void stop(SoundVoice voice, long sample) {
        schedule(Event.Kind.STOP, voice, 0, 0, sample);
    }

    /**
     * Cancels a voice's pending releases and releases it at a new sample position instead, for a note that is held
     * longer than first planned.
     *
     * @return false if the voice has already released
     */
    public boolean moveStop(SoundVoice voice, long sample) {
        boolean pending = events.removeIf(event -> event.kind == Event.Kind.STOP && event.voice == voice);
        if (pending) {
            stop(voice, sample);
        }
        return pending;
    }

    private void schedule(Event.Kind kind, SoundVoice voice, int input, float value, long sample) {
        events.add(new Event(Math.max(sample, position), nextSequence++, kind, voice, input, value));
    }

    /** Replaces {@code count} samples of {@code out} from {@code offset} with the next mixed samples, limited to -1..1. */
    public void render(float[] out, int offset, int count) {
        Arrays.fill(out, offset, offset + count, 0);
        int done = 0;
        while (done < count) {
            applyDueEvents();
            int segment = count - done;
            Event next = events.peek();
            if (next != null) {
                segment = (int) Math.min(segment, next.sample - position);
            }
            renderVoices(out, offset + done, segment);
            done += segment;
            position += segment;
        }
        for (int i = offset; i < offset + count; i++) {
            out[i] = Math.max(-1, Math.min(1, out[i]));
        }
    }

    /** Renders the next {@code samples} samples into a new array. */
    public float[] renderOffline(int samples) {
        float[] out = new float[samples];
        render(out, 0, samples);
        return out;
    }

    private void applyDueEvents() {
        Event event = events.peek();
        while (event != null && event.sample <= position) {
            events.poll();
            apply(event);
            event = events.peek();
        }
    }

    private void apply(Event event) {
        switch (event.kind) {
            case START -> active[activeCount++] = event.voice;
            case SET -> event.voice.setInput(event.input, event.value);
            case STOP -> event.voice.stop();
        }
    }

    private void renderVoices(float[] out, int offset, int count) {
        int kept = 0;
        for (int i = 0; i < activeCount; i++) {
            SoundVoice voice = active[i];
            voice.render(out, offset, count);
            if (voice.isFinished()) {
                reserved--;
            } else {
                active[kept++] = voice;
            }
        }
        Arrays.fill(active, kept, activeCount, null);
        activeCount = kept;
    }

    private static final class Event implements Comparable<Event> {

        private enum Kind {
            START,
            SET,
            STOP
        }

        private final long sample;
        private final long sequence;
        private final Kind kind;
        private final SoundVoice voice;
        private final int input;
        private final float value;

        private Event(long sample, long sequence, Kind kind, SoundVoice voice, int input, float value) {
            this.sample = sample;
            this.sequence = sequence;
            this.kind = kind;
            this.voice = voice;
            this.input = input;
            this.value = value;
        }

        @Override
        public int compareTo(Event other) {
            int order = Long.compare(sample, other.sample);
            return order != 0 ? order : Long.compare(sequence, other.sequence);
        }
    }
}
