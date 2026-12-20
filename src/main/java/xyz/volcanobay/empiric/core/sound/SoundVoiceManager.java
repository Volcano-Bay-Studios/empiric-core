package xyz.volcanobay.empiric.core.sound;

import java.util.Arrays;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongSupplier;

/**
 * Runs any number of voices and renders as many as the CPU and output allow.
 *
 * <p>The control methods can be called from any thread and take effect at the start of the next block. {@link
 * #renderBlock()} must only run on one thread at a time and doesn't allocate. When a block takes too long the budget
 * shrinks and the least audible voices fade out, so overload never stutters the whole mix.
 */
public final class SoundVoiceManager {

    /** The budget never adapts below this. */
    public static final int MIN_BUDGET = 4;
    /** How many mixer buses exist. */
    public static final int MAX_BUSES = 16;
    private static final long BLOCK_NANOS = SoundFormat.BLOCK_SIZE * 1_000_000_000L / SoundFormat.SAMPLE_RATE;
    private static final float HIGH_LOAD = 0.7f;
    private static final float LOW_LOAD = 0.4f;
    private static final float LOAD_SMOOTHING = 0.2f;
    private static final float KEEP_BONUS = 1.25f;
    private static final int GROW_INTERVAL = 8;

    private final SoundOutput output;
    private final int maxBudget;
    private final LongSupplier clock;
    private final Queue<Command> commands = new ConcurrentLinkedQueue<>();
    private final AtomicInteger live = new AtomicInteger();
    private final float[] block = new float[SoundFormat.BLOCK_SIZE];
    private final SoundBusCompressor[] compressors = new SoundBusCompressor[MAX_BUSES];
    private final float[] busPower = new float[MAX_BUSES];
    private final float[] busGainFrom = new float[MAX_BUSES];
    private final float[] busGainTo = new float[MAX_BUSES];
    private final float[] busReduction = new float[MAX_BUSES];
    private ManagedVoice[] voices = new ManagedVoice[256];
    private int capacity = voices.length;
    private int voiceCount;
    private int blocksSinceGrow;
    private float smoothedLoad;
    private volatile int budget;
    private volatile int rendered;
    private volatile float load;
    private volatile long timeline;
    private volatile boolean clockPaused;

    /** @param maxBudget the most voices rendered at once, which should match the channels the output can hold */
    public SoundVoiceManager(SoundOutput output, int maxBudget) {
        this(output, maxBudget, System::nanoTime);
    }

    /** @param clock the time source in nanoseconds used to measure render cost */
    public SoundVoiceManager(SoundOutput output, int maxBudget, LongSupplier clock) {
        this.output = output;
        this.maxBudget = maxBudget;
        this.clock = clock;
        this.budget = maxBudget;
        for (int i = 0; i < MAX_BUSES; i++) {
            compressors[i] = new SoundBusCompressor();
            compressors[i].configure(SoundBusSettings.DEFAULT);
            busGainFrom[i] = 1;
            busGainTo[i] = 1;
        }
    }

    /** Changes how a bus compresses. Takes effect at the next block. */
    public void setBus(int bus, SoundBusSettings settings) {
        Command command = new Command(Command.Kind.BUS, null, bus, 0, null);
        command.settings = settings;
        commands.add(command);
    }

    /** How many decibels a bus was turned down in the last block. */
    public float busReduction(int bus) {
        return busReduction[bus];
    }

    /** Starts a voice. A voice can only be played once. */
    public synchronized void play(ManagedVoice voice) {
        int count = live.incrementAndGet();
        ManagedVoice[] grown = null;
        if (count > capacity) {
            capacity = Math.max(count, capacity * 2);
            grown = new ManagedVoice[capacity];
        }
        voice.markStart(timeline);
        commands.add(new Command(Command.Kind.PLAY, voice, 0, 0, grown));
    }

    /**
     * Starts a voice at an exact position on the {@link #clock}, so timing doesn't depend on block boundaries. A
     * position already passed starts it at once. Schedule at least two blocks ahead for the attack to stay intact.
     */
    public synchronized void playAt(ManagedVoice voice, long sample) {
        int count = live.incrementAndGet();
        ManagedVoice[] grown = null;
        if (count > capacity) {
            capacity = Math.max(count, capacity * 2);
            grown = new ManagedVoice[capacity];
        }
        Command command = new Command(Command.Kind.PLAY, voice, 0, 0, grown);
        command.start = sample;
        voice.markStart(sample);
        commands.add(command);
    }

    /**
     * Turns a held note from {@link #playAt} into the next note of a slur. At {@code sample} it takes the new frequency
     * and velocity, and it now releases at {@code end} instead. Safe from any thread.
     *
     * @return false if the voice will have released or ended by then, so the new note needs a voice of its own
     */
    public boolean slurAt(ManagedVoice voice, long sample, long end, float frequency, float velocity) {
        if (!voice.holdsAt(sample)) {
            return false;
        }
        SoundDefinition definition = voice.definition();
        voice.setInputAt(definition.inputIndex("frequency"), frequency, sample);
        voice.setInputAt(definition.inputIndex("velocity"), velocity, sample);
        releaseAt(voice, end);
        return true;
    }

    /** Makes a voice from {@link #playAt} release at a position on the {@link #clock}. Safe from any thread. */
    public void releaseAt(ManagedVoice voice, long sample) {
        voice.setLength(Math.max(0, sample - voice.scheduledStart()));
    }

    /** The sample position of the next block to render. It doesn't advance while {@link #setClockPaused paused}. */
    public long clock() {
        return timeline;
    }

    /** Holds the {@link #clock}, for when the game pauses and voices hold in place. */
    public void setClockPaused(boolean paused) {
        clockPaused = paused;
    }

    /** Changes an input. The value is clamped to the input's range and NaN is ignored. */
    public void set(ManagedVoice voice, int input, float value) {
        commands.add(new Command(Command.Kind.SET, voice, input, value, null));
    }

    /** Releases a voice. Its envelopes play out, or it fades quickly if it has none. */
    public void stop(ManagedVoice voice) {
        commands.add(new Command(Command.Kind.STOP, voice, 0, 0, null));
    }

    /** Ends every voice at once. */
    public void stopAll() {
        commands.add(new Command(Command.Kind.STOP_ALL, null, 0, 0, null));
    }

    /** Voices that exist, rendered or not. */
    public int voiceCount() {
        return live.get();
    }

    /** Voices rendered in the last block. */
    public int renderedCount() {
        return rendered;
    }

    /** How many voices may render right now. */
    public int budget() {
        return budget;
    }

    public int maxBudget() {
        return maxBudget;
    }

    /** The smoothed share of each block's time spent rendering, where 1 means no time to spare. */
    public float load() {
        return load;
    }

    /**
     * Forgets every output channel after the output was torn down, without calling {@link SoundOutput#release}. Voices
     * keep running silently. Call it only while {@link #renderBlock()} can't be running.
     */
    public void resetOutput() {
        for (int i = 0; i < voiceCount; i++) {
            voices[i].holdsOutput = false;
            voices[i].blockGain = 0;
        }
        rendered = 0;
    }

    /** Advances every voice by one block and sends the rendered ones to the output. */
    public void renderBlock() {
        long start = clock.getAsLong();
        applyCommands();
        rank();
        int renderedNow = 0;
        int allowed = budget;
        for (int i = allowed; i < voiceCount; i++) {
            ManagedVoice voice = voices[i];
            if (voice.holdsOutput) {
                renderVoice(voice, 0);
                renderedNow++;
            } else {
                skipVoice(voice);
            }
        }
        for (int i = 0; i < Math.min(allowed, voiceCount); i++) {
            ManagedVoice voice = voices[i];
            if (voice.score <= 0) {
                if (voice.holdsOutput) {
                    renderVoice(voice, 0);
                    renderedNow++;
                } else {
                    skipVoice(voice);
                }
                continue;
            }
            if (!voice.holdsOutput && output.acquire(voice)) {
                voice.holdsOutput = true;
                voice.blockGain = 0;
            }
            if (voice.holdsOutput) {
                renderVoice(voice, 1);
                renderedNow++;
            } else {
                skipVoice(voice);
            }
        }
        updateBuses();
        removeFinished();
        if (!clockPaused) {
            timeline += SoundFormat.BLOCK_SIZE;
        }
        rendered = renderedNow;
        adaptBudget(clock.getAsLong() - start, renderedNow);
    }

    private void applyCommands() {
        Command command = commands.poll();
        while (command != null) {
            apply(command);
            command = commands.poll();
        }
    }

    private void apply(Command command) {
        switch (command.kind) {
            case PLAY -> {
                if (command.grown != null && command.grown.length > voices.length) {
                    System.arraycopy(voices, 0, command.grown, 0, voiceCount);
                    voices = command.grown;
                }
                if (command.start >= 0) {
                    command.voice.schedule(command.start, timeline);
                }
                voices[voiceCount++] = command.voice;
            }
            case SET -> command.voice.applyInput(command.input, command.value);
            case STOP -> command.voice.applyStop();
            case BUS -> compressors[command.input].configure(command.settings);
            case STOP_ALL -> {
                for (int i = 0; i < voiceCount; i++) {
                    voices[i].kill();
                }
            }
        }
    }

    private void rank() {
        for (int i = 0; i < voiceCount; i++) {
            ManagedVoice voice = voices[i];
            float score = voice.waitsPastNextBlock() ? 0 : Math.max(0, voice.audibility()) * Math.max(0, voice.priority());
            voice.score = voice.holdsOutput ? score * KEEP_BONUS : score;
        }
        for (int i = 1; i < voiceCount; i++) {
            ManagedVoice voice = voices[i];
            int slot = i - 1;
            while (slot >= 0 && voices[slot].score < voice.score) {
                voices[slot + 1] = voices[slot];
                slot--;
            }
            voices[slot + 1] = voice;
        }
    }

    private void skipVoice(ManagedVoice voice) {
        if (!voice.isPaused()) {
            voice.skipBlock();
        }
    }

    private void renderVoice(ManagedVoice voice, float targetGain) {
        Arrays.fill(block, 0);
        boolean paused = voice.isPaused();
        if (paused && voice.blockGain == 0) {
            if (targetGain == 0) {
                output.release(voice);
                voice.holdsOutput = false;
            } else {
                output.submit(voice, block, SoundFormat.BLOCK_SIZE);
            }
            return;
        }
        voice.renderBlock(block);
        applyBus(voice);
        float gain = voice.blockGain;
        float fadeTo = paused ? 0 : targetGain;
        if (gain != fadeTo) {
            float step = (fadeTo - gain) / SoundFormat.BLOCK_SIZE;
            for (int i = 0; i < SoundFormat.BLOCK_SIZE; i++) {
                gain += step;
                block[i] *= gain;
            }
            voice.blockGain = fadeTo;
        }
        output.submit(voice, block, SoundFormat.BLOCK_SIZE);
        if (targetGain == 0) {
            output.release(voice);
            voice.holdsOutput = false;
        }
    }

    private void applyBus(ManagedVoice voice) {
        int bus = voice.bus();
        float power = 0;
        for (int i = 0; i < SoundFormat.BLOCK_SIZE; i++) {
            power += block[i] * block[i];
        }
        float audibility = Math.max(0, voice.audibility());
        busPower[bus] += power / SoundFormat.BLOCK_SIZE * audibility * audibility;
        float from = busGainFrom[bus];
        float to = busGainTo[bus];
        if (from == 1 && to == 1) {
            return;
        }
        float step = (to - from) / SoundFormat.BLOCK_SIZE;
        for (int i = 0; i < SoundFormat.BLOCK_SIZE; i++) {
            from += step;
            block[i] *= from;
        }
    }

    private void updateBuses() {
        for (int i = 0; i < MAX_BUSES; i++) {
            busGainFrom[i] = busGainTo[i];
            busGainTo[i] = compressors[i].update((float) Math.sqrt(busPower[i]));
            busReduction[i] = (float) compressors[i].reductionDb();
            busPower[i] = 0;
        }
    }

    private void removeFinished() {
        int kept = 0;
        for (int i = 0; i < voiceCount; i++) {
            ManagedVoice voice = voices[i];
            if (!voice.voice.isFinished()) {
                voices[kept++] = voice;
                continue;
            }
            if (voice.holdsOutput) {
                output.release(voice);
                voice.holdsOutput = false;
            }
            voice.markFinished();
            live.decrementAndGet();
        }
        Arrays.fill(voices, kept, voiceCount, null);
        voiceCount = kept;
    }

    private void adaptBudget(long nanos, int renderedNow) {
        float blockLoad = (float) nanos / BLOCK_NANOS;
        smoothedLoad += (blockLoad - smoothedLoad) * LOAD_SMOOTHING;
        load = smoothedLoad;
        blocksSinceGrow++;
        if (smoothedLoad > HIGH_LOAD && renderedNow > MIN_BUDGET) {
            budget = Math.max(MIN_BUDGET, renderedNow - 1);
            blocksSinceGrow = 0;
        } else if (smoothedLoad < LOW_LOAD && budget < maxBudget && blocksSinceGrow >= GROW_INTERVAL) {
            budget = budget + 1;
            blocksSinceGrow = 0;
        }
    }

    private static final class Command {

        private enum Kind {
            PLAY,
            SET,
            STOP,
            BUS,
            STOP_ALL
        }

        private final Kind kind;
        private final ManagedVoice voice;
        private final int input;
        private final float value;
        private final ManagedVoice[] grown;
        private SoundBusSettings settings;
        long start = -1;

        private Command(Kind kind, ManagedVoice voice, int input, float value, ManagedVoice[] grown) {
            this.kind = kind;
            this.voice = voice;
            this.input = input;
            this.value = value;
            this.grown = grown;
        }
    }
}
