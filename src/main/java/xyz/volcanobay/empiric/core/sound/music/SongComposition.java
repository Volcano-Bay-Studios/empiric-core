package xyz.volcanobay.empiric.core.sound.music;

import xyz.volcanobay.empiric.core.data.DataException;
import xyz.volcanobay.empiric.core.data.tree.DataNode;
import xyz.volcanobay.empiric.core.sound.fx.EffectRouting;
import xyz.volcanobay.empiric.core.sound.fx.Effects;
import xyz.volcanobay.empiric.core.sound.fx.MixGraph;
import xyz.volcanobay.empiric.core.data.value.DataObject;

import java.util.Collection;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToDoubleFunction;
import java.util.Set;

/** Plays a {@link MusicSong}. Building one checks the whole song, so a mistake is reported before anything plays. */
public final class SongComposition implements MusicComposition {

    private static final long PLACEMENT_MIX = 0x9E3779B97F4A7C15L;
    private static final int PHRASE_BARS = 4;
    private static final double MAX_FADE = 32;
    private static final double EPSILON = 1e-9;
    private static final int BAR_HISTORY = 64;

    private final MusicSong song;
    private final List<String> followers;
    private double transitionBeat;
    private double transitionFade;
    private MusicSong.Clip stinger;
    private MusicSong.Track stingerTrack;
    private double stingerBeat;
    private final Scale scale;
    private final int root;
    private final int beats;
    private final int endBar;
    private final Map<String, MusicSong.Track> tracks = new HashMap<>();
    private final Map<String, MusicSong.Clip> clips = new HashMap<>();
    private final Map<String, MusicSong.Section> sections = new HashMap<>();
    private final Map<String, NoteGenerator.Settings> melodies = new HashMap<>();
    private final Map<String, Float> states = new HashMap<>();
    private final Map<String, Integer> polyphony = new LinkedHashMap<>();
    private final Map<String, Map<Integer, MusicSong.Pad>> kits = new HashMap<>();
    private final int[] written = new int[BAR_HISTORY];
    private long writtenCount;
    private int cursor;
    private boolean finished;
    private double skipUntil;

    /** @throws DataException if the song has a mistake, naming where */
    public SongComposition(MusicSong song) {
        this(song, 0);
    }

    /**
     * @param startBar the bar of the song to start from
     * @throws DataException if the song has a mistake, naming where
     */
    public SongComposition(MusicSong original, int startBar) {
        MusicSong song = SongDocument.migrated(original);
        this.song = song;
        followers = Modulators.followers(song);
        if (!(song.bpm() > 0) || Double.isInfinite(song.bpm())) {
            throw new DataException("bpm must be above 0");
        }
        if (song.beatsPerBar() <= 0) {
            throw new DataException("beats_per_bar must be at least 1");
        }
        if (song.barsPerChord() <= 0) {
            throw new DataException("bars_per_chord must be at least 1");
        }
        if (song.chords() == null || song.chords().isEmpty()) {
            throw new DataException("chords needs at least one degree");
        }
        scale = Scale.named(song.scale());
        if (scale == null) {
            throw new DataException("Unknown scale " + song.scale() + ", expected one of " + Scale.names());
        }
        try {
            root = Pitch.parse(song.key());
        } catch (IllegalArgumentException e) {
            throw new DataException("key: " + e.getMessage());
        }
        beats = song.beatsPerBar();
        for (String state : song.states().keys()) {
            states.put(state, (float) song.states().getDouble(state, 0));
        }
        readTracks();
        readClips();
        endBar = readPlacements();
        readSections();
        cursor = Math.max(0, startBar);
        if (cursor >= endBar) {
            cursor = 0;
        }
    }

    private void readTracks() {
        for (MusicSong.Track track : song.tracks()) {
            if (MusicSong.MASTER.equals(track.id())) {
                throw new DataException("The track id \"" + MusicSong.MASTER + "\" is reserved for the master output");
            }
            if (track.id().isEmpty() || tracks.put(track.id(), track) != null) {
                throw new DataException("Track ids must be set and different, found \"" + track.id() + "\"");
            }
            if (track.polyphony() < 1) {
                throw new DataException("Track " + track.id() + " needs a polyphony of at least 1");
            }
            for (MusicSong.Automation automation : track.automation()) {
                if (!MusicSong.Automation.TARGETS.contains(automation.target()) && !automation.target().startsWith(MusicSong.Automation.PAD_PREFIX)
                        && !automation.target().startsWith(MusicSong.Automation.SEND_PREFIX)) {
                    throw new DataException("Track " + track.id() + " automates unknown target " + automation.target());
                }
            }
            for (int index = 0; index < track.effects().size(); index++) {
                MusicSong.Effect effect = track.effects().get(index);
                for (int input : effect.inputs()) {
                    if (input >= index || input < EffectRouting.NONE) {
                        throw new DataException("Track " + track.id() + " has an effect fed by something after it");
                    }
                }
                if (Effects.type(effect.type()) == null) {
                    throw new DataException("Track " + track.id() + " uses unknown effect " + effect.type());
                }
                for (MusicSong.Automation automation : effect.automation()) {
                    if (!hasParam(effect.type(), automation.target())) {
                        throw new DataException("Track " + track.id() + " automates unknown setting " + automation.target() + " of " + effect.type());
                    }
                }
            }
            if (!track.output().isEmpty() && MixGraph.wouldLoop(song, track.id(), track.output())) {
                throw new DataException("Track " + track.id() + " outputs back into itself");
            }
            for (MusicSong.Send send : track.sends()) {
                if (MixGraph.wouldLoop(song, track.id(), send.target())) {
                    throw new DataException("Track " + track.id() + " sends back into itself");
                }
            }
            if (track.pads().isEmpty()) {
                polyphony.merge(track.sound(), track.polyphony(), Math::max);
                continue;
            }
            Map<Integer, MusicSong.Pad> kit = new HashMap<>();
            for (MusicSong.Pad pad : track.pads()) {
                if (pad.sound().isEmpty() || kit.put(pad.pitch(), pad) != null) {
                    throw new DataException("Track " + track.id() + " has a drum with no sound or a repeated note");
                }
                polyphony.merge(pad.sound(), track.polyphony(), Math::max);
            }
            kits.put(track.id(), kit);
        }
    }

    private void readClips() {
        for (MusicSong.Clip clip : song.clips()) {
            if (clip.id().isEmpty() || clips.put(clip.id(), clip) != null) {
                throw new DataException("Clip ids must be set and different, found \"" + clip.id() + "\"");
            }
            if (!(clip.length() > 0)) {
                throw new DataException("Clip " + clip.id() + " needs a length above 0");
            }
            for (MusicSong.Note note : clip.notes()) {
                if (note.beat() < 0 || !(note.length() > 0)) {
                    throw new DataException("Clip " + clip.id() + " has a note with a bad beat or length");
                }
            }
            if (!clip.melody().keys().isEmpty()) {
                melodies.put(clip.id(), NoteGenerator.Settings.read(clip.id(), clip.melody()));
            }
        }
    }

    private int readPlacements() {
        double end = beats;
        for (MusicSong.Placement placement : song.placements()) {
            MusicSong.Clip clip = clips.get(placement.clip());
            if (clip == null) {
                throw new DataException("A placement uses unknown clip " + placement.clip());
            }
            MusicSong.Track track = tracks.get(placement.track());
            if (track == null) {
                throw new DataException("A placement uses unknown track " + placement.track());
            }
            if (!clip.isAudio() && track.sound().isEmpty() && track.pads().isEmpty()) {
                throw new DataException("Track " + track.id() + " needs a sound to play clip " + clip.id());
            }
            if (placement.beat() < 0 || placement.repeat() < 1 || placement.length() < 0 || placement.offset() < 0) {
                throw new DataException("Clip " + placement.clip() + " is placed with a bad beat or repeat");
            }
            if (placement.volume() < 0 || placement.fadeIn() < 0 || placement.fadeOut() < 0) {
                throw new DataException("Clip " + placement.clip() + " is placed with a negative volume or fade");
            }
            end = Math.max(end, placement.beat() + placement.span(clip.length()));
        }
        for (MusicSong.Section section : song.sections()) {
            end = Math.max(end, (section.bar() + (double) section.bars()) * beats);
        }
        return (int) Math.ceil(end / beats - EPSILON);
    }

    private void readSections() {
        Set<String> targets = new HashSet<>();
        for (MusicSong.Section section : song.sections()) {
            if (section.name().isEmpty() || sections.put(section.name(), section) != null) {
                throw new DataException("Section names must be set and different, found \"" + section.name() + "\"");
            }
            if (section.bar() < 0 || section.bars() < 1) {
                throw new DataException("Section " + section.name() + " has a bad start or length");
            }
            if (!section.next().isEmpty()) {
                targets.add(section.next());
            }
            for (MusicSong.Branch branch : section.branches()) {
                if (!MusicSong.Branch.TIMINGS.contains(branch.timing())) {
                    throw new DataException("Section " + section.name() + " has an unknown jump timing " + branch.timing());
                }
                if (!(branch.fade() >= 0) || branch.fade() > MAX_FADE) {
                    throw new DataException("Section " + section.name() + " has a fade outside 0 to " + MAX_FADE + " beats");
                }
                targets.add(branch.to());
            }
        }
        for (String target : targets) {
            if (!sections.containsKey(target)) {
                throw new DataException("A section goes to unknown section " + target);
            }
        }
    }

    public double bpm() {
        return song.bpm();
    }

    public int beatsPerBar() {
        return beats;
    }

    /** How many notes each sound can hold. */
    public Map<String, Integer> polyphony() {
        return polyphony;
    }

    /** The starting value of each state the song names. */
    public Map<String, Float> states() {
        return states;
    }

    /** The bar of the song that will be written next. */
    public int cursor() {
        return cursor;
    }

    /**
     * Which bar of the song a bar of playback is, following loops and section jumps.
     *
     * @param index a bar of playback, from 0
     * @return the song's bar, or -1 if it isn't known
     */
    public int songBar(long index) {
        if (index < 0 || index >= writtenCount || index < writtenCount - BAR_HISTORY) {
            return -1;
        }
        return written[(int) Math.floorMod(index, (long) BAR_HISTORY)];
    }

    /** Takes over the record of bars already played from the composition this one replaces. */
    public void continueFrom(SongComposition previous) {
        System.arraycopy(previous.written, 0, written, 0, BAR_HISTORY);
        writtenCount = previous.writtenCount;
        transitionBeat = previous.transitionBeat;
        transitionFade = previous.transitionFade;
        if (previous.stinger != null && clips.containsKey(previous.stinger.id()) && tracks.containsKey(previous.stingerTrack.id())) {
            stinger = clips.get(previous.stinger.id());
            stingerTrack = tracks.get(previous.stingerTrack.id());
            stingerBeat = previous.stingerBeat;
        }
    }

    /** Leaves out notes before a song beat in the next bar composed, so playback can start partway through a bar. */
    public void skipBefore(double beat) {
        skipUntil = beat;
    }

    /** How many bars long the song is. */
    public int bars() {
        return endBar;
    }

    /** Whether a song that doesn't loop has reached its end. */
    public boolean isFinished() {
        return finished;
    }

    @Override
    public void compose(MusicBar bar) {
        if (bar.tempo() != song.bpm()) {
            bar.setTempo(song.bpm());
        }
        if (finished) {
            return;
        }
        jumpEarly(bar);
        written[(int) Math.floorMod(bar.index(), (long) BAR_HISTORY)] = cursor;
        writtenCount = bar.index() + 1;
        double from = cursor * (double) beats;
        double to = from + beats;
        for (int i = 0; i < song.placements().size(); i++) {
            MusicSong.Placement placement = song.placements().get(i);
            MusicSong.Track track = tracks.get(placement.track());
            if (!track.muted() && holds(bar, placement.above(), placement.below(), placement.outside())) {
                play(bar, placement, track, clips.get(placement.clip()), from, to);
            }
        }
        playStinger(bar);
        skipUntil = 0;
        advance(bar);
    }

    private void jumpEarly(MusicBar bar) {
        MusicSong.Section current = sectionAt(cursor);
        if (current == null || cursor == current.bar()) {
            return;
        }
        int into = cursor - current.bar();
        for (MusicSong.Branch branch : current.branches()) {
            boolean ready = branch.timing().equals(MusicSong.Branch.NEXT_BAR)
                    || branch.timing().equals(MusicSong.Branch.NEXT_PHRASE) && into % PHRASE_BARS == 0;
            MusicSong.Section target = sections.get(branch.to());
            if (ready && target != null && target != current && holds(bar, branch.above(), branch.below(), branch.outside())) {
                beginTransition(bar.index(), branch);
                cursor = target.bar();
                return;
            }
        }
    }

    private void beginTransition(long atBar, MusicSong.Branch branch) {
        transitionBeat = atBar * (double) beats;
        transitionFade = branch.fade();
        if (!branch.stinger().isEmpty() && clips.containsKey(branch.stinger()) && tracks.containsKey(branch.stingerTrack())) {
            stinger = clips.get(branch.stinger());
            stingerTrack = tracks.get(branch.stingerTrack());
            stingerBeat = transitionBeat;
        }
    }

    private double fadeAt(double playbackBeat) {
        if (transitionFade <= 0 || playbackBeat >= transitionBeat + transitionFade) {
            return 1;
        }
        return Math.max(0, (playbackBeat - transitionBeat) / transitionFade);
    }

    private void playStinger(MusicBar bar) {
        if (stinger == null) {
            return;
        }
        double barStart = bar.index() * (double) beats;
        if (stingerBeat >= barStart + beats) {
            return;
        }
        if (barStart >= stingerBeat + stinger.length()) {
            stinger = null;
            return;
        }
        Map<Integer, MusicSong.Pad> kit = kits.get(stingerTrack.id());
        for (MusicSong.Note note : stinger.notes()) {
            double at = stingerBeat + note.beat();
            if (at < barStart - EPSILON || at >= barStart + beats - EPSILON || note.beat() >= stinger.length() - EPSILON) {
                continue;
            }
            String sound = stingerTrack.sound();
            double level = stingerTrack.volume();
            if (kit != null) {
                MusicSong.Pad pad = kit.get(note.pitch());
                if (pad == null) {
                    continue;
                }
                sound = pad.sound();
                level *= pad.volume();
            }
            bar.channelNote(stingerTrack.id(), sound, Math.max(0, at - barStart), note.length(), note.pitch(), (float) (note.velocity() * level));
        }
    }

    private void play(MusicBar bar, MusicSong.Placement placement, MusicSong.Track track, MusicSong.Clip clip, double from, double to) {
        if (clip.isAudio()) {
            playAudio(bar, placement, track, clip, from, to);
            return;
        }
        double end = placement.beat() + placement.span(clip.length());
        double origin = placement.origin();
        NoteGenerator.Settings generated = settingsAt(bar, clip, melodies.get(clip.id()), Math.max(from, placement.beat()));
        NoteGenerator.Harmony harmony = generated == null ? null : NoteGenerator.Harmony.of(song);
        int first = Math.max(0, (int) Math.floor((Math.max(from, placement.beat()) - origin) / clip.length() + EPSILON));
        for (int pass = first; ; pass++) {
            double start = origin + pass * clip.length();
            if (start >= Math.min(to, end) - EPSILON) {
                return;
            }
            emit(bar, placement, track, clip.notes(), clip, start, from, to, end);
            if (generated != null) {
                float amount = generated.state().isEmpty() ? 0 : state(bar, generated.state());
                emit(bar, placement, track, NoteGenerator.generate(generated, clip.id(), harmony, start, clip.length(), pass, amount), clip, start, from, to, end);
            }
        }
    }

    private void playAudio(MusicBar bar, MusicSong.Placement placement, MusicSong.Track track, MusicSong.Clip clip, double from, double to) {
        double length = clip.length();
        if (!(length > 0)) {
            return;
        }
        double end = placement.beat() + placement.span(length);
        double origin = placement.origin();
        double latest = Math.min(to, end) - EPSILON;
        int first = Math.max(0, (int) Math.floor((Math.max(Math.max(from, skipUntil), placement.beat()) - origin) / length + EPSILON));
        for (int pass = first; ; pass++) {
            double passStart = origin + pass * length;
            if (passStart >= latest) {
                return;
            }
            double start = Math.max(Math.max(passStart, placement.beat()), skipUntil);
            double stop = Math.min(passStart + length, end);
            if (start < from - EPSILON || start >= latest || stop <= start + EPSILON) {
                continue;
            }
            bar.audio(new MusicBar.AudioPart(track.id(), clip.audio(), passStart - from, start - from, stop - from, placement.beat() - from, end - from,
                    placement.fadeIn(), placement.fadeOut(), (float) placement.volume()));
        }
    }

    private void emit(MusicBar bar, MusicSong.Placement placement, MusicSong.Track track, List<MusicSong.Note> notes, MusicSong.Clip clip, double start, double from, double to, double end) {
        double earliest = Math.max(Math.max(from, skipUntil), placement.beat()) - EPSILON;
        double latest = Math.min(to, end) - EPSILON;
        Map<Integer, MusicSong.Pad> kit = kits.get(track.id());
        for (MusicSong.Note note : notes) {
            double at = start + note.beat();
            if (note.beat() >= clip.length() - EPSILON || at < earliest || at >= latest) {
                continue;
            }
            String sound = track.sound();
            double level = track.volume();
            if (kit != null) {
                MusicSong.Pad pad = kit.get(note.pitch());
                if (pad == null) {
                    continue;
                }
                sound = pad.sound();
                MusicSong.Automation keyed = track.automationFor(MusicSong.Automation.PAD_PREFIX + note.pitch());
                double padLevel = keyed == null ? Double.NaN : keyed.valueAt(at, name -> state(bar, name));
                level *= Double.isNaN(padLevel) ? pad.volume() : padLevel;
            }
            bar.channelNote(track.id(), sound, Math.max(0, at - from), Math.min(note.length(), end - at), note.pitch(), (float) ((note.velocity() * level) * fadeAt(bar.index() * (double) beats + at - from)));
        }
    }

    private static boolean hasParam(String type, String key) {
        for (Effects.Param param : Effects.type(type).params()) {
            if (param.key().equals(key)) {
                return true;
            }
        }
        return false;
    }

    private NoteGenerator.Settings settingsAt(MusicBar bar, MusicSong.Clip clip, NoteGenerator.Settings base, double beat) {
        return keyframedSettings(clip, base, beat, name -> state(bar, name));
    }

    /**
     * A clip's generator settings with its keyframes applied at one moment.
     *
     * @param base the clip's settings without keyframes
     * @param beat the song beat to read keyframes at
     * @param states the current value of a game state
     * @return the settings to generate with, which are {@code base} if nothing changes them
     */
    public static NoteGenerator.Settings keyframedSettings(MusicSong.Clip clip, NoteGenerator.Settings base, double beat, ToDoubleFunction<String> states) {
        if (base == null || clip.automation().isEmpty()) {
            return base;
        }
        DataNode melody = clip.melody().node().copy();
        for (MusicSong.Automation automation : clip.automation()) {
            double value = automation.valueAt(beat, states);
            if (Double.isNaN(value)) {
                continue;
            }
            if (NoteGenerator.WHOLE_SETTINGS.contains(automation.target())) {
                melody.put(automation.target(), DataNode.of(Math.round(value)));
            } else {
                melody.put(automation.target(), DataNode.of(value));
            }
        }
        try {
            return NoteGenerator.Settings.read(clip.id(), DataObject.of(melody));
        } catch (DataException e) {
            return base;
        }
    }

    @Override
    public void automateEffects(String channel, double beat, MusicSequencer<?> sequencer, EffectSink sink) {
        MusicSong.Track track = channelTrack(channel);
        if (track == null || track.effects().isEmpty() && track.sends().isEmpty()) {
            return;
        }
        double at = songBeat(beat);
        for (MusicSong.Automation automation : track.automation()) {
            if (automation.target().startsWith(MusicSong.Automation.SEND_PREFIX)) {
                double value = automation.valueAt(at, name -> sequencer.state(name, states.getOrDefault(name, 0f)));
                if (!Double.isNaN(value)) {
                    sink.set(-1, automation.target().substring(MusicSong.Automation.SEND_PREFIX.length()), (float) value);
                }
            }
        }
        for (int i = 0; i < track.effects().size(); i++) {
            for (MusicSong.Automation automation : track.effects().get(i).automation()) {
                double value = automation.valueAt(at, name -> sequencer.state(name, states.getOrDefault(name, 0f)));
                if (!Double.isNaN(value)) {
                    sink.set(i, automation.target(), (float) value);
                }
            }
        }
    }

    private double songBeat(double beat) {
        long bar = (long) Math.floor(beat / beats);
        int songBar = songBar(bar);
        return songBar < 0 ? beat : songBar * (double) beats + (beat - bar * (double) beats);
    }

    /** The modulators in this song that follow a track's loudness. */
    public List<String> followers() {
        return followers;
    }

    @Override
    public Collection<String> channels() {
        List<String> channels = new ArrayList<>(tracks.keySet());
        channels.add(MusicSong.MASTER);
        return channels;
    }

    private MusicSong.Track channelTrack(String channel) {
        return MusicSong.MASTER.equals(channel) ? song.master() : tracks.get(channel);
    }

    @Override
    public MusicMix mix(String channel, double beat, MusicSequencer<?> sequencer) {
        MusicSong.Track track = channelTrack(channel);
        if (track == null) {
            return MusicMix.FLAT;
        }
        return track.mixAt(songBeat(beat), name -> sequencer.state(name, states.getOrDefault(name, 0f)));
    }

    private float state(MusicBar bar, String name) {
        return bar.state(name, states.getOrDefault(name, 0f));
    }

    private boolean holds(MusicBar bar, DataObject above, DataObject below, DataObject outside) {
        return StateRule.holds(above, below, outside, name -> state(bar, name));
    }

    private void advance(MusicBar bar) {
        MusicSong.Section current = sectionAt(cursor);
        cursor++;
        if (current != null && cursor >= current.bar() + current.bars()) {
            MusicSong.Branch branch = firstHolding(bar, current);
            MusicSong.Section target = branch != null ? sections.get(branch.to()) : current.next().isEmpty() ? null : sections.get(current.next());
            if (branch != null) {
                beginTransition(bar.index() + 1, branch);
            }
            if (target != null) {
                cursor = target.bar();
                return;
            }
        }
        if (cursor >= endBar) {
            if (song.loop()) {
                cursor = 0;
            } else {
                finished = true;
            }
        }
    }

    private MusicSong.Section sectionAt(int at) {
        for (MusicSong.Section section : song.sections()) {
            if (at >= section.bar() && at < section.bar() + section.bars()) {
                return section;
            }
        }
        return null;
    }

    private MusicSong.Branch firstHolding(MusicBar bar, MusicSong.Section section) {
        for (MusicSong.Branch branch : section.branches()) {
            if (holds(bar, branch.above(), branch.below(), branch.outside())) {
                return branch;
            }
        }
        return null;
    }
}
