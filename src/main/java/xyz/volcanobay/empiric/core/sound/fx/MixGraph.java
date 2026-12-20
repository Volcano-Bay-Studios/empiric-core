package xyz.volcanobay.empiric.core.sound.fx;

import xyz.volcanobay.empiric.core.data.value.DataObject;
import xyz.volcanobay.empiric.core.sound.SoundFormat;
import xyz.volcanobay.empiric.core.sound.music.AudioCue;
import xyz.volcanobay.empiric.core.sound.music.MusicMix;
import xyz.volcanobay.empiric.core.sound.music.MusicSong;
import xyz.volcanobay.empiric.core.sound.music.SongDocument;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Mixes a song's tracks into one stereo stream. Notes feed a track's {@link Channel}, the channel runs its effect chain,
 * and the result passes to the channel it outputs to or to the master. The master runs its own chain and then a limiter,
 * so a loud mix is turned down instead of clipping.
 *
 * <p>{@link #configure}, {@link #channel}, {@link #play} and {@link #stopAudio} belong to the game thread. {@link #render},
 * {@link #playAudio} and {@link Channel#add} belong to the audio thread. Channels go to sleep after a few seconds of silence, so idle effects cost nothing.
 */
public final class MixGraph {

    /** How many samples later a track is heard, from the limiter looking ahead. */
    public static final int LATENCY = Limiter.LATENCY;

    private static final int BLOCK = SoundFormat.BLOCK_SIZE;
    private static final int SLEEP_BLOCKS = 5 * SoundFormat.SAMPLE_RATE / BLOCK;
    private static final float QUIET = 1e-5f;
    private static final int SPECTRUM_SIZE = 1024;
    private static final int RAMP_SAMPLES = 64;
    private static final int RAMP_STEPS = SoundFormat.SAMPLE_RATE / 20 / RAMP_SAMPLES;

    private final Map<String, Channel> channels = new ConcurrentHashMap<>();
    private final Map<String, Meter> meters = new ConcurrentHashMap<>();
    private final AtomicReference<List<Plan>> pending = new AtomicReference<>();
    private final Channel master = new Channel();
    private final Limiter limiter = new Limiter();
    private List<Channel> order = new ArrayList<>();
    private volatile Set<String> routed = Set.of();
    private volatile boolean awake;
    private final ConcurrentLinkedQueue<Object> audioCommands = new ConcurrentLinkedQueue<>();
    private final List<AudioCue> audio = new ArrayList<>();
    private final float[] audioLeft = new float[BLOCK];
    private final float[] audioRight = new float[BLOCK];
    private volatile int audioPlaying;

    private record StopAudio(Object owner, long at) {
    }

    private record ParamKey(int effect, String param) {
    }

    private static final class Ramp {

        private final int effect;
        private final String param;
        private float value;
        private float step;
        private int remaining;

        private Ramp(int effect, String param, float value) {
            this.effect = effect;
            this.param = param;
            this.value = value;
        }
    }

    private record SendPlan(String id, Channel target, float amount) {
    }

    private record Plan(Channel channel, List<MusicSong.Effect> effects, List<AudioEffect> fresh, Channel target, List<SendPlan> sends, List<Channel> keys, Meter meter, MusicMix mix, double volume, boolean muted) {
    }

    /** Holds how loud a track has recently been, for a level display. */
    public static final class Meter {

        private static final float FALL = 0.8f;
        private static final float FOLLOW_FALL = 0.92f;

        private volatile float peak;
        private volatile float follow;

        private void record(float level) {
            peak = Math.max(peak, level);
            follow = Math.max(level, follow * FOLLOW_FALL);
        }

        /** A smoothed level for modulators to follow, which reading doesn't disturb. */
        public float follow() {
            return follow;
        }

        /** The recent peak level, which then falls so the display can settle. */
        public float read() {
            float level = peak;
            peak = level * FALL;
            return level;
        }
    }

    private static boolean feeds(MusicSong.Track track, String target) {
        if (track.output().equals(target)) {
            return true;
        }
        for (MusicSong.Send send : track.sends()) {
            if (send.target().equals(target)) {
                return true;
            }
        }
        for (MusicSong.Effect effect : track.effects()) {
            if (target.equals(effect.params().getString(Effects.SOURCE, ""))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether pointing a track's output at another would make audio feed back into itself.
     *
     * @param source the track being routed
     * @param target the track it would output to
     */
    public static boolean wouldLoop(MusicSong song, String source, String target) {
        Map<String, MusicSong.Track> byId = new HashMap<>();
        for (MusicSong.Track track : song.tracks()) {
            byId.put(track.id(), track);
        }
        return reaches(byId, target, source, new HashSet<>());
    }

    private static boolean reaches(Map<String, MusicSong.Track> tracks, String from, String goal, Set<String> seen) {
        if (from.equals(goal)) {
            return true;
        }
        MusicSong.Track track = tracks.get(from);
        if (track == null || !seen.add(from)) {
            return false;
        }
        if (!track.output().isEmpty() && reaches(tracks, track.output(), goal, seen)) {
            return true;
        }
        for (MusicSong.Send send : track.sends()) {
            if (reaches(tracks, send.target(), goal, seen)) {
                return true;
            }
        }
        return false;
    }

    /** Applies a song's effects and routing, keeping effects that are still there so their tails carry on. Null clears it. */
    public void configure(MusicSong original) {
        MusicSong song = original == null ? null : SongDocument.migrated(original);
        List<Plan> plans = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        if (song != null) {
            Map<String, MusicSong.Track> byId = new HashMap<>();
            for (MusicSong.Track track : song.tracks()) {
                byId.put(track.id(), track);
                ids.add(track.id());
            }
            List<MusicSong.Track> sorted = new ArrayList<>();
            Set<String> visited = new HashSet<>();
            for (MusicSong.Track track : song.tracks()) {
                visit(song, track, visited, sorted);
            }
            for (MusicSong.Track track : sorted) {
                MusicSong.Track output = byId.get(track.output());
                Channel target = output == null ? master : channels.computeIfAbsent(output.id(), id -> new Channel());
                Channel channel = channels.computeIfAbsent(track.id(), id -> new Channel());
                MusicSong.Mix mix = track.mix();
                MusicMix start = new MusicMix(1, (float) mix.pan(), 0, 0, 1, 1);
                List<SendPlan> sends = new ArrayList<>();
                for (MusicSong.Send send : track.sends()) {
                    if (byId.containsKey(send.target())) {
                        sends.add(new SendPlan(send.target(), channels.computeIfAbsent(send.target(), id -> new Channel()), (float) send.amount()));
                    }
                }
                List<Channel> keys = new ArrayList<>();
                for (MusicSong.Effect effect : track.effects()) {
                    String source = effect.params().getString(Effects.SOURCE, "");
                    keys.add(byId.containsKey(source) ? channels.computeIfAbsent(source, id -> new Channel()) : null);
                }
                plans.add(new Plan(channel, track.effects(), freshEffects(channel, track.effects()), target, sends, keys, meter(track.id()), start, track.volume(), track.muted()));
            }
        }
        plans.add(masterPlan(song));
        channels.keySet().retainAll(ids);
        routed = Set.copyOf(ids);
        pending.set(plans);
    }

    private Plan masterPlan(MusicSong song) {
        MusicSong.Track track = song == null ? MusicSong.DEFAULT.master() : song.master();
        MusicSong.Mix mix = track.mix();
        MusicMix start = new MusicMix(1, (float) mix.pan(), 0, 0, 1, 1);
        List<Channel> keys = new ArrayList<>();
        for (MusicSong.Effect effect : track.effects()) {
            String source = effect.params().getString(Effects.SOURCE, "");
            keys.add(channels.get(source));
        }
        return new Plan(master, track.effects(), freshEffects(master, track.effects()), null, List.of(), keys, meter(MusicSong.MASTER), start, track.volume(), false);
    }

    /**
     * Creates, on the calling thread, the effects a channel won't be able to reuse, so the audio thread never allocates
     * their buffers. A slot the channel can reuse is null.
     */
    private static List<AudioEffect> freshEffects(Channel channel, List<MusicSong.Effect> effects) {
        List<String> available = new ArrayList<>(channel.types);
        List<AudioEffect> fresh = new ArrayList<>(effects.size());
        for (MusicSong.Effect effect : effects) {
            int reuse = available.indexOf(effect.type());
            if (reuse >= 0) {
                available.set(reuse, "");
                fresh.add(null);
            } else {
                fresh.add(Effects.create(effect.type()));
            }
        }
        return fresh;
    }

    private static void visit(MusicSong song, MusicSong.Track track, Set<String> visited, List<MusicSong.Track> sorted) {
        if (!visited.add(track.id())) {
            return;
        }
        for (MusicSong.Track other : song.tracks()) {
            if (feeds(other, track.id())) {
                visit(song, other, visited, sorted);
            }
        }
        sorted.add(track);
    }

    /** The channel of a track or of {@link MusicSong#MASTER}, or null if the current song has no such track. */
    public Channel channel(String trackId) {
        if (MusicSong.MASTER.equals(trackId)) {
            return master;
        }
        return routed.contains(trackId) ? channels.get(trackId) : null;
    }

    /** The meter of a track, created if needed. */
    public Meter meter(String trackId) {
        return meters.computeIfAbsent(trackId, id -> new Meter());
    }

    /** A track's recent peak level, where 1 is full scale. */
    public float level(String trackId) {
        Meter meter = meters.get(trackId);
        return meter == null ? 0 : meter.read();
    }

    /** Whether any channel may still produce sound, or an audio clip is playing or about to. */
    public boolean isAwake() {
        return awake || audioPlaying > 0 || !audioCommands.isEmpty();
    }

    /** Starts an audio clip. Call it from the game thread. It plays from the next {@link #playAudio} that reaches it. */
    public void play(AudioCue cue) {
        audioCommands.add(cue);
    }

    /**
     * Stops the audio clips one owner started, fading them out quickly from a timeline position. Clips that start later
     * are dropped. Call it from the game thread.
     *
     * @param owner whose clips to stop, or null for every clip
     */
    public void stopAudio(Object owner, long at) {
        audioCommands.add(new StopAudio(owner, at));
    }

    /**
     * Mixes the audio clips sounding during one block into their tracks. Call it on the audio thread before
     * {@link #render}, once for each block the timeline moves through. Skip it while the timeline is held, so clips
     * hold in place.
     *
     * @param blockStart the block's first sample on the timeline
     */
    public void playAudio(long blockStart) {
        Object command = audioCommands.poll();
        while (command != null) {
            if (command instanceof AudioCue cue) {
                audio.add(cue);
            } else if (command instanceof StopAudio stop) {
                stopPlaying(stop, blockStart);
            }
            command = audioCommands.poll();
        }
        long blockEnd = blockStart + BLOCK;
        Iterator<AudioCue> playing = audio.iterator();
        while (playing.hasNext()) {
            AudioCue cue = playing.next();
            if (cue.end() <= blockStart) {
                playing.remove();
                continue;
            }
            long from = Math.max(cue.start(), blockStart);
            long to = Math.min(cue.end(), blockEnd);
            Channel channel = MusicSong.MASTER.equals(cue.channel()) || cue.channel().isEmpty() ? master : channels.get(cue.channel());
            if (from < to && channel != null) {
                mixCue(cue, channel, blockStart, from, to);
            }
            if (cue.end() <= blockEnd) {
                playing.remove();
            }
        }
        audioPlaying = audio.size();
    }

    private void stopPlaying(StopAudio stop, long blockStart) {
        long at = Math.max(stop.at(), blockStart);
        for (int i = audio.size() - 1; i >= 0; i--) {
            AudioCue cue = audio.get(i);
            if (stop.owner() != null && stop.owner() != cue.owner()) {
                continue;
            }
            if (cue.start() >= at) {
                audio.remove(i);
            } else if (cue.end() > at + AudioCue.DECLICK) {
                audio.set(i, new AudioCue(cue.owner(), cue.channel(), cue.left(), cue.right(), cue.gain(), cue.origin(), cue.start(), at + AudioCue.DECLICK,
                        cue.fadeInFrom(), cue.fadeInTo(), cue.fadeOutFrom(), cue.fadeOutTo()));
            }
        }
    }

    private void mixCue(AudioCue cue, Channel channel, long blockStart, long from, long to) {
        Arrays.fill(audioLeft, 0);
        Arrays.fill(audioRight, 0);
        float[] left = cue.left();
        float[] right = cue.right();
        for (long sample = from; sample < to; sample++) {
            long frame = sample - cue.origin();
            if (frame < 0 || frame >= left.length) {
                continue;
            }
            float gain = cue.gainAt(sample);
            int index = (int) (sample - blockStart);
            audioLeft[index] = left[(int) frame] * gain;
            audioRight[index] = right[(int) frame] * gain;
        }
        channel.addStereo(audioLeft, audioRight);
    }

    /** Marks the graph as having work, for when a note is about to arrive. */
    private void wake() {
        awake = true;
    }

    private void applyPending() {
        List<Plan> plans = pending.getAndSet(null);
        if (plans == null) {
            return;
        }
        List<Channel> next = new ArrayList<>(plans.size());
        for (Plan plan : plans) {
            plan.channel().apply(plan);
            if (plan.channel() != master) {
                next.add(plan.channel());
            }
        }
        for (Channel old : order) {
            if (!next.contains(old)) {
                old.orphan();
                if (!old.isAsleep()) {
                    next.add(old);
                }
            }
        }
        order = next;
    }

    /**
     * Renders one block. Call it once per block after every note has been added.
     *
     * @param left receives the left channel
     * @param right receives the right channel
     */
    public void render(float[] left, float[] right) {
        applyPending();
        Arrays.fill(left, 0, BLOCK, 0);
        Arrays.fill(right, 0, BLOCK, 0);
        boolean running = false;
        for (int i = 0; i < order.size(); i++) {
            running |= order.get(i).process(left, right);
        }
        running |= master.process(left, right);
        limiter.process(left, right, BLOCK);
        awake = running;
    }

    /** One track's path through the mix. */
    public final class Channel {

        private final float[] noteInput = new float[BLOCK];
        private final float[] busLeft = new float[BLOCK];
        private final float[] busRight = new float[BLOCK];
        private final float[] left = new float[BLOCK];
        private final float[] right = new float[BLOCK];
        private final float[] recent = new float[SPECTRUM_SIZE];
        private final Map<ParamKey, Float> changes = new ConcurrentHashMap<>();
        private final Map<ParamKey, Ramp> ramps = new HashMap<>();
        private final List<Ramp> gliding = new ArrayList<>();
        private final float[] stepLeft = new float[RAMP_SAMPLES];
        private final float[] stepRight = new float[RAMP_SAMPLES];
        private int[][] routes = new int[0][];
        private boolean[] routeOutputs = new boolean[0];
        private boolean branched;
        private float[][] nodeLeft = new float[0][];
        private float[][] nodeRight = new float[0][];
        private float[] sendPlayed = new float[0];
        private float playedBus = Float.NaN;
        private float playedLeftPan = Float.NaN;
        private float playedRightPan = Float.NaN;
        private final float[] keyLevels = new float[BLOCK];
        private boolean keyWritten;
        private Meter meter;
        private volatile int recentAt;
        private List<AudioEffect> effects = new ArrayList<>();
        private volatile List<String> types = List.of();
        private boolean[] enabled = new boolean[0];
        private Channel target;
        private String[] sendIds = new String[0];
        private Channel[] sendTargets = new Channel[0];
        private float[] sendAmounts = new float[0];
        private volatile MusicMix mix = MusicMix.FLAT;
        private double volume = 1;
        private boolean muted;
        private boolean orphaned;
        private boolean hasNotes;
        private boolean hasBus;
        private int idle = SLEEP_BLOCKS;

        private Channel() {
        }

        private void apply(Plan plan) {
            List<AudioEffect> oldEffects = effects;
            List<String> oldTypes = new ArrayList<>(types);
            List<AudioEffect> nextEffects = new ArrayList<>();
            List<String> nextTypes = new ArrayList<>();
            boolean[] nextEnabled = new boolean[plan.effects().size()];
            for (int i = 0; i < plan.effects().size(); i++) {
                MusicSong.Effect effect = plan.effects().get(i);
                int reuse = oldTypes.indexOf(effect.type());
                AudioEffect instance;
                if (reuse >= 0) {
                    instance = oldEffects.get(reuse);
                    oldTypes.set(reuse, "");
                } else {
                    instance = plan.fresh().get(i) != null ? plan.fresh().get(i) : Effects.create(effect.type());
                }
                if (instance == null) {
                    continue;
                }
                DataObject params = effect.params();
                Effects.configure(instance, effect.type(), params);
                if (instance instanceof KeyedEffect keyed) {
                    Channel source = plan.keys().get(i);
                    keyed.setKey(source == null ? null : source.keyLevels);
                }
                nextEnabled[nextEffects.size()] = effect.enabled();
                nextEffects.add(instance);
                nextTypes.add(effect.type());
            }
            effects = nextEffects;
            types = List.copyOf(nextTypes);
            enabled = nextEnabled;
            branched = nextEffects.size() == plan.effects().size() && EffectRouting.isBranched(plan.effects());
            if (branched) {
                routes = EffectRouting.inputs(plan.effects());
                routeOutputs = EffectRouting.outputs(plan.effects());
                if (nodeLeft.length < nextEffects.size()) {
                    nodeLeft = new float[nextEffects.size()][BLOCK];
                    nodeRight = new float[nextEffects.size()][BLOCK];
                }
            }
            target = plan.target();
            meter = plan.meter();
            int sendCount = plan.sends().size();
            String[] nextIds = new String[sendCount];
            Channel[] nextTargets = new Channel[sendCount];
            float[] nextAmounts = new float[sendCount];
            for (int i = 0; i < sendCount; i++) {
                SendPlan send = plan.sends().get(i);
                nextIds[i] = send.id();
                nextTargets[i] = send.target();
                nextAmounts[i] = send.amount();
            }
            float[] nextPlayed = new float[sendCount];
            for (int i = 0; i < sendCount; i++) {
                nextPlayed[i] = nextAmounts[i];
                for (int old = 0; old < sendIds.length; old++) {
                    if (sendIds[old].equals(nextIds[i])) {
                        nextPlayed[i] = sendPlayed[old];
                    }
                }
            }
            sendPlayed = nextPlayed;
            sendIds = nextIds;
            sendTargets = nextTargets;
            sendAmounts = nextAmounts;
            ramps.clear();
            gliding.clear();
            volume = plan.volume();
            muted = plan.muted();
            orphaned = false;
            mix = plan.mix();
        }

        private void orphan() {
            orphaned = true;
            effects = new ArrayList<>();
            types = List.of();
            enabled = new boolean[0];
            branched = false;
            target = master;
            sendIds = new String[0];
            sendTargets = new Channel[0];
            sendAmounts = new float[0];
            sendPlayed = new float[0];
            ramps.clear();
            gliding.clear();
        }

        private boolean isAsleep() {
            return idle >= SLEEP_BLOCKS && !hasNotes && !hasBus;
        }

        /**
         * Adds a block of one note. Call it on the audio thread.
         *
         * @param gain the note's loudness
         */
        public void add(float[] samples, int count, float gain) {
            add(samples, count, gain, gain);
        }

        /**
         * Adds a block of one note whose loudness moves smoothly across the block. Call it on the audio thread.
         *
         * @param from the loudness at the start of the block
         * @param to the loudness at the end of the block
         */
        public void add(float[] samples, int count, float from, float to) {
            float step = (to - from) / count;
            for (int i = 0; i < count; i++) {
                noteInput[i] += samples[i] * (from + step * (i + 1));
            }
            hasNotes = true;
            wake();
        }

        /** Adds a block of stereo sound that enters the track like a send, before its effects. Call it on the audio thread. */
        public void addStereo(float[] blockLeft, float[] blockRight) {
            for (int i = 0; i < BLOCK; i++) {
                busLeft[i] += blockLeft[i];
                busRight[i] += blockRight[i];
            }
            hasBus = true;
            wake();
        }

        /**
         * Sets one effect's setting from the game thread, which takes effect on the next block.
         *
         * @param effect the effect's place in the chain
         */
        public void setEffect(int effect, String param, float value) {
            changes.put(new ParamKey(effect, param), value);
        }

        private void applyChanges() {
            if (changes.isEmpty()) {
                return;
            }
            for (Map.Entry<ParamKey, Float> change : changes.entrySet()) {
                ParamKey key = change.getKey();
                if (key.effect() < 0) {
                    for (int i = 0; i < sendIds.length; i++) {
                        if (sendIds[i].equals(key.param())) {
                            sendAmounts[i] = change.getValue();
                        }
                    }
                } else if (key.effect() < effects.size()) {
                    glide(key, change.getValue());
                }
                changes.remove(key, change.getValue());
            }
        }

        private void glide(ParamKey key, float target) {
            Ramp ramp = ramps.get(key);
            if (ramp == null || key.param().equals("mode")) {
                if (ramp == null) {
                    ramps.put(key, new Ramp(key.effect(), key.param(), target));
                } else {
                    ramp.value = target;
                    ramp.remaining = 0;
                    gliding.remove(ramp);
                }
                effects.get(key.effect()).set(key.param(), target);
                return;
            }
            if (ramp.remaining == 0) {
                gliding.add(ramp);
            }
            ramp.step = (target - ramp.value) / RAMP_STEPS;
            ramp.remaining = RAMP_STEPS;
        }

        private void runEffects() {
            if (gliding.isEmpty()) {
                chain(left, right, BLOCK);
                return;
            }
            for (int offset = 0; offset < BLOCK; offset += RAMP_SAMPLES) {
                for (int r = gliding.size() - 1; r >= 0; r--) {
                    Ramp ramp = gliding.get(r);
                    ramp.value += ramp.step;
                    ramp.remaining--;
                    if (ramp.effect < effects.size()) {
                        effects.get(ramp.effect).set(ramp.param, ramp.value);
                    }
                    if (ramp.remaining == 0) {
                        gliding.remove(r);
                    }
                }
                int size = Math.min(RAMP_SAMPLES, BLOCK - offset);
                System.arraycopy(left, offset, stepLeft, 0, size);
                System.arraycopy(right, offset, stepRight, 0, size);
                chain(stepLeft, stepRight, size);
                System.arraycopy(stepLeft, 0, left, offset, size);
                System.arraycopy(stepRight, 0, right, offset, size);
            }
        }

        private void chain(float[] inLeft, float[] inRight, int count) {
            if (!branched) {
                for (int i = 0; i < effects.size(); i++) {
                    if (enabled[i]) {
                        effects.get(i).process(inLeft, inRight, count);
                    }
                }
                return;
            }
            for (int node = 0; node < effects.size(); node++) {
                float[] nodeL = nodeLeft[node];
                float[] nodeR = nodeRight[node];
                Arrays.fill(nodeL, 0, count, 0);
                Arrays.fill(nodeR, 0, count, 0);
                for (int source : routes[node]) {
                    float[] fromL = source == EffectRouting.TRACK ? inLeft : nodeLeft[source];
                    float[] fromR = source == EffectRouting.TRACK ? inRight : nodeRight[source];
                    for (int i = 0; i < count; i++) {
                        nodeL[i] += fromL[i];
                        nodeR[i] += fromR[i];
                    }
                }
                if (enabled[node]) {
                    effects.get(node).process(nodeL, nodeR, count);
                }
            }
            Arrays.fill(inLeft, 0, count, 0);
            Arrays.fill(inRight, 0, count, 0);
            for (int node = 0; node < effects.size(); node++) {
                if (routeOutputs[node]) {
                    for (int i = 0; i < count; i++) {
                        inLeft[i] += nodeLeft[node][i];
                        inRight[i] += nodeRight[node][i];
                    }
                }
            }
        }

        /** Sets the mix from the game thread, which takes effect on the next block. */
        public void setMix(MusicMix value) {
            mix = value;
        }

        private boolean process(float[] masterLeft, float[] masterRight) {
            if (isAsleep()) {
                if (keyWritten) {
                    Arrays.fill(keyLevels, 0);
                    keyWritten = false;
                }
                return false;
            }
            applyChanges();
            MusicMix current = mix;
            float busGain = (float) volume * current.gain();
            boolean hadInput = hasNotes || hasBus;
            float fromBus = Float.isNaN(playedBus) ? busGain : playedBus;
            float busStep = (busGain - fromBus) / BLOCK;
            playedBus = busGain;
            for (int i = 0; i < BLOCK; i++) {
                float gain = fromBus + busStep * (i + 1);
                left[i] = noteInput[i] + busLeft[i] * gain;
                right[i] = noteInput[i] + busRight[i] * gain;
            }
            if (hasNotes) {
                Arrays.fill(noteInput, 0);
                hasNotes = false;
            }
            if (hasBus) {
                Arrays.fill(busLeft, 0);
                Arrays.fill(busRight, 0);
                hasBus = false;
            }
            runEffects();
            float leftPan = Math.min(1, 1 - current.pan());
            float rightPan = Math.min(1, 1 + current.pan());
            float fromLeftPan = Float.isNaN(playedLeftPan) ? leftPan : playedLeftPan;
            float fromRightPan = Float.isNaN(playedRightPan) ? rightPan : playedRightPan;
            float leftPanStep = (leftPan - fromLeftPan) / BLOCK;
            float rightPanStep = (rightPan - fromRightPan) / BLOCK;
            playedLeftPan = leftPan;
            playedRightPan = rightPan;
            float peak = 0;
            int written = recentAt;
            for (int i = 0; i < BLOCK; i++) {
                float l = left[i];
                float r = right[i];
                if (!Float.isFinite(l) || !Float.isFinite(r)) {
                    l = 0;
                    r = 0;
                }
                left[i] = l * (fromLeftPan + leftPanStep * (i + 1));
                right[i] = r * (fromRightPan + rightPanStep * (i + 1));
                peak = Math.max(peak, Math.max(Math.abs(left[i]), Math.abs(right[i])));
                recent[(written + i) % SPECTRUM_SIZE] = (left[i] + right[i]) / 2;
                keyLevels[i] = muted ? 0 : Math.max(Math.abs(left[i]), Math.abs(right[i]));
            }
            keyWritten = true;
            if (meter != null && !muted) {
                meter.record(peak);
            }
            recentAt = (written + BLOCK) % SPECTRUM_SIZE;
            idle = hadInput || peak > QUIET ? 0 : Math.min(SLEEP_BLOCKS, idle + 1);
            if (muted || peak <= QUIET) {
                return !isAsleep();
            }
            if (target != null) {
                for (int i = 0; i < BLOCK; i++) {
                    target.busLeft[i] += left[i];
                    target.busRight[i] += right[i];
                }
                target.hasBus = true;
            } else {
                for (int i = 0; i < BLOCK; i++) {
                    masterLeft[i] += left[i];
                    masterRight[i] += right[i];
                }
            }
            for (int s = 0; s < sendTargets.length; s++) {
                Channel receiver = sendTargets[s];
                float amount = sendPlayed[s];
                float amountStep = (sendAmounts[s] - amount) / BLOCK;
                sendPlayed[s] = sendAmounts[s];
                for (int i = 0; i < BLOCK; i++) {
                    float level = amount + amountStep * (i + 1);
                    receiver.busLeft[i] += left[i] * level;
                    receiver.busRight[i] += right[i] * level;
                }
                receiver.hasBus = true;
            }
            return true;
        }

        /**
         * Measures how loud this track recently was at some frequencies. It is for display and may be slightly torn.
         *
         * @param frequencies the frequencies in hertz
         * @param decibels receives each level
         * @return false if the track is asleep
         */
        public boolean spectrum(double[] frequencies, double[] decibels) {
            if (isAsleep()) {
                return false;
            }
            int start = recentAt;
            for (int f = 0; f < frequencies.length; f++) {
                double coefficient = 2 * Math.cos(2 * Math.PI * frequencies[f] / SoundFormat.SAMPLE_RATE);
                double previous = 0;
                double before = 0;
                for (int i = 0; i < SPECTRUM_SIZE; i++) {
                    double window = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / (SPECTRUM_SIZE - 1));
                    double next = recent[(start + i) % SPECTRUM_SIZE] * window + coefficient * previous - before;
                    before = previous;
                    previous = next;
                }
                double power = previous * previous + before * before - coefficient * previous * before;
                decibels[f] = 10 * Math.log10(Math.max(1e-12, power * 16 / (SPECTRUM_SIZE * (double) SPECTRUM_SIZE)));
            }
            return true;
        }
    }
}
