package xyz.volcanobay.empiric.core.sound;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * A voice played through a {@link SoundVoiceManager}. Extend it to carry platform data such as a position.
 *
 * <p>The manager renders the voices with the highest {@code audibility * priority}. The others stay silent, but their
 * clocks and envelopes keep running, and they fade back in when there is room. Audibility and priority can be set from
 * any thread.
 */
public class ManagedVoice {

    final SoundVoice voice;
    private final SoundVoice cheap;
    private final float[] crossfade;
    private final int[] cheapInputs;
    private boolean playingCheap;
    private volatile boolean lowDetail;
    private volatile int bus;
    boolean holdsOutput;
    float blockGain;
    float score;
    private volatile float audibility = 1;
    private volatile float priority = 1;
    private volatile long position;
    private volatile boolean paused;
    private volatile boolean finished;
    private volatile boolean faulted;
    private volatile long length = -1;
    private volatile long scheduledStart;
    private long delay;
    private boolean lengthReached;
    private final Queue<TimedInput> incoming = new ConcurrentLinkedQueue<>();
    private final List<TimedInput> timed = new ArrayList<>();

    private record TimedInput(long sample, int input, float value) {
    }

    /** @param seed decides all of the voice's randomness */
    public ManagedVoice(SoundDefinition definition, long seed) {
        this(definition, seed, null);
    }

    /**
     * @param seed decides all of the voice's randomness
     * @param lod a cheaper definition to play while {@link #setLowDetail low detail} is on, or null for none
     */
    public ManagedVoice(SoundDefinition definition, long seed, SoundDefinition lod) {
        this.voice = new SoundVoice(definition, seed);
        this.cheap = lod == null ? null : new SoundVoice(lod, seed);
        this.crossfade = lod == null ? null : new float[SoundFormat.BLOCK_SIZE];
        this.cheapInputs = new int[definition.inputCount()];
        for (int i = 0; i < cheapInputs.length; i++) {
            cheapInputs[i] = lod == null ? -1 : lod.inputIndex(definition.input(i).name());
        }
    }

    public SoundDefinition definition() {
        return voice.definition();
    }

    public long seed() {
        return voice.seed();
    }

    public float audibility() {
        return audibility;
    }

    /** @param audibility how loud the voice is at the listener, from 0. A voice at 0 is never rendered. */
    public void setAudibility(float audibility) {
        this.audibility = audibility;
    }

    public float priority() {
        return priority;
    }

    /** @param priority a multiplier on audibility when choosing which voices to render, from 0 */
    public void setPriority(float priority) {
        this.priority = priority;
    }

    public boolean isFinished() {
        return finished;
    }

    /** Whether the voice was killed for producing an invalid sample. */
    public boolean isFaulted() {
        return faulted;
    }

    /** How many samples of the voice have been produced. Safe from any thread. */
    public long position() {
        return position;
    }

    /** The mixer bus this voice is on. */
    public int bus() {
        return bus;
    }

    /** @param bus the mixer bus, from 0 to below {@link SoundVoiceManager#MAX_BUSES} */
    public void setBus(int bus) {
        this.bus = Math.max(0, Math.min(SoundVoiceManager.MAX_BUSES - 1, bus));
    }

    /** Whether this voice has a cheaper definition to switch to. */
    public boolean hasLod() {
        return cheap != null;
    }

    /** Whether the cheaper definition is asked for. */
    public boolean isLowDetail() {
        return lowDetail;
    }

    /** Switches to or from the cheaper definition with a short crossfade. Does nothing without one. Safe from any thread. */
    public void setLowDetail(boolean lowDetail) {
        this.lowDetail = lowDetail;
    }

    /** Sets an input before the voice is played. */
    public void presetInput(int index, float value) {
        applyInput(index, value);
    }

    void applyInput(int index, float value) {
        voice.setInput(index, value);
        if (cheap != null && cheapInputs[index] >= 0) {
            cheap.setInput(cheapInputs[index], value);
        }
    }

    /**
     * Changes an input at an exact position on the {@link SoundVoiceManager#clock}, for changes inside a note such as
     * the next pitch of a slur. A position already passed applies at once. Safe from any thread.
     */
    public void setInputAt(int index, float value, long sample) {
        if (index >= 0) {
            incoming.add(new TimedInput(sample, index, value));
        }
    }

    /** Whether the voice will still be holding its note at a position on the clock, before it releases or ends. */
    public boolean holdsAt(long sample) {
        long limit = length;
        return !finished && (limit < 0 || sample < scheduledStart + limit);
    }

    /** Applies the timed inputs that are due and returns how many samples remain until the next one. */
    private int applyDueInputs() {
        TimedInput next = incoming.poll();
        while (next != null) {
            timed.add(next);
            next = incoming.poll();
        }
        if (timed.isEmpty()) {
            return Integer.MAX_VALUE;
        }
        long now = voice.position();
        long soonest = Long.MAX_VALUE;
        for (int i = 0; i < timed.size(); i++) {
            TimedInput input = timed.get(i);
            long at = input.sample() - scheduledStart;
            if (at <= now) {
                applyInput(input.input(), input.value());
                timed.remove(i);
                i--;
            } else {
                soonest = Math.min(soonest, at);
            }
        }
        return (int) Math.min(Integer.MAX_VALUE, soonest - now);
    }

    private void renderTimed(float[] out, int offset, int size) {
        int done = 0;
        while (done < size) {
            int part = Math.min(size - done, applyDueInputs());
            voice.render(out, offset + done, part);
            done += part;
        }
    }

    void applyStop() {
        voice.stop();
        if (cheap != null) {
            cheap.stop();
        }
    }

    void kill() {
        voice.kill();
        if (cheap != null) {
            cheap.kill();
        }
    }

    /**
     * Sets how many samples the voice plays before it releases by itself. It can be shortened while playing.
     *
     * @param length samples from the voice's start, or below 0 to hold until stopped
     */
    public void setLength(long length) {
        this.length = length;
    }

    long scheduledStart() {
        return scheduledStart;
    }

    void markStart(long start) {
        scheduledStart = start;
    }

    void schedule(long start, long now) {
        scheduledStart = start;
        delay = Math.max(0, start - now);
    }

    boolean waitsPastNextBlock() {
        return delay >= SoundFormat.BLOCK_SIZE * 2L;
    }

    private int takeDelay() {
        if (delay >= SoundFormat.BLOCK_SIZE) {
            delay -= SoundFormat.BLOCK_SIZE;
            return SoundFormat.BLOCK_SIZE;
        }
        int offset = (int) delay;
        delay = 0;
        return offset;
    }

    private boolean cancelledBeforeStart() {
        if (delay > 0 && length == 0) {
            kill();
            return true;
        }
        return false;
    }

    private void checkLength() {
        long limit = length;
        if (!lengthReached && limit >= 0 && voice.position() >= limit) {
            lengthReached = true;
            applyStop();
        }
    }

    void skipBlock() {
        if (cancelledBeforeStart()) {
            return;
        }
        int count = SoundFormat.BLOCK_SIZE - takeDelay();
        if (count == 0) {
            return;
        }
        applyDueInputs();
        voice.skip(count);
        if (cheap != null) {
            cheap.skip(count);
        }
        updatePosition();
        checkLength();
    }

    /** Renders one block of whichever definition is active, crossfading on the block where that changes. */
    void renderBlock(float[] out) {
        if (cancelledBeforeStart()) {
            return;
        }
        int offset = takeDelay();
        int size = SoundFormat.BLOCK_SIZE - offset;
        if (size == 0) {
            return;
        }
        if (cheap == null) {
            renderTimed(out, offset, size);
            updatePosition();
            checkLength();
            return;
        }
        applyDueInputs();
        boolean wantCheap = lowDetail && !cheap.isFinished();
        if (wantCheap == playingCheap) {
            if (playingCheap) {
                voice.skip(size);
                cheap.render(out, offset, size);
            } else {
                cheap.skip(size);
                voice.render(out, offset, size);
            }
        } else {
            Arrays.fill(crossfade, 0);
            SoundVoice incoming = wantCheap ? cheap : voice;
            SoundVoice outgoing = wantCheap ? voice : cheap;
            outgoing.render(crossfade, offset, size);
            incoming.render(out, offset, size);
            for (int i = 0; i < size; i++) {
                float mix = (i + 1f) / size;
                out[offset + i] = out[offset + i] * mix + crossfade[offset + i] * (1 - mix);
            }
            playingCheap = wantCheap;
        }
        updatePosition();
        checkLength();
    }

    /**
     * Runs the voice forward to a sample so it plays from there, sounding exactly as it would have. Call this before
     * playing the voice.
     */
    public void startAt(long sample) {
        float[] scratch = new float[SoundFormat.BLOCK_SIZE];
        while (voice.position() < sample && !voice.isFinished()) {
            checkLength();
            Arrays.fill(scratch, 0);
            int count = (int) Math.min(SoundFormat.BLOCK_SIZE, sample - voice.position());
            if (!lengthReached && length >= 0) {
                count = (int) Math.min(count, length - voice.position());
            }
            count = Math.min(count, applyDueInputs());
            voice.render(scratch, 0, count);
            if (cheap != null) {
                cheap.skip(count);
            }
        }
        updatePosition();
    }

    void updatePosition() {
        position = voice.position();
    }

    /** Whether the voice is held in place. A paused voice makes no sound and its time doesn't advance. */
    public boolean isPaused() {
        return paused;
    }

    /** Holds the voice in place or lets it continue, with a short fade so neither clicks. Safe from any thread. */
    public void setPaused(boolean paused) {
        this.paused = paused;
    }

    /** Whether the voice is being rendered right now. Only meaningful on the audio thread. */
    public boolean isRendered() {
        return holdsOutput;
    }

    void markFinished() {
        faulted = voice.isFaulted();
        finished = true;
    }
}
