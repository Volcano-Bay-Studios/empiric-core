package xyz.volcanobay.empiric.core.sound.music;

import xyz.volcanobay.empiric.core.data.value.DataObject;
import xyz.volcanobay.empiric.core.sound.editor.SoundEditHistory;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * A song being edited, with undo. Songs are immutable, so each edit swaps in a new one and undo restores an older one.
 *
 * <p>A gesture such as a mouse drag counts as one undo step, from {@link #beginGesture} to {@link #endGesture}.
 */
public final class SongDocument {

    private static final int HISTORY_LIMIT = 200;
    private static final long MERGE_NANOS = 1_000_000_000L;

    private final SoundEditHistory<MusicSong> history = new SoundEditHistory<>(HISTORY_LIMIT);
    private MusicSong song;
    private MusicSong saved;
    private boolean inGesture;
    private boolean gestureRecorded;
    private String mergeKey = "";
    private long mergeTime;

    public SongDocument(MusicSong song) {
        this.song = song;
        this.saved = song;
    }

    /** A small starting song with one instrument and one empty clip. */
    public static MusicSong starter(String sound) {
        MusicSong.Track track = new MusicSong.Track("track_1", "Lead", sound, 1, MusicSequencer.DEFAULT_POLYPHONY, false);
        MusicSong.Clip clip = new MusicSong.Clip("clip_1", "Clip 1", 16, List.of(), DataObject.EMPTY);
        MusicSong.Placement placement = new MusicSong.Placement("track_1", "clip_1", 0, 1, DataObject.EMPTY, DataObject.EMPTY);
        return new MusicSong(120, 4, "C4", "major", List.of(0), 1, true, DataObject.EMPTY, List.of(track), List.of(clip), List.of(placement), List.of());
    }

    public MusicSong song() {
        return song;
    }

    /** Whether the song differs from when it was opened or last saved. */
    public boolean isDirty() {
        return !song.equals(saved);
    }

    public void markSaved() {
        saved = song;
    }

    /** Marks the song as not yet written anywhere, as with an imported file. */
    public void markUnsaved() {
        saved = null;
    }

    /** Starts a gesture, so its edits undo together. */
    public void beginGesture() {
        inGesture = true;
        gestureRecorded = false;
    }

    public void endGesture() {
        inGesture = false;
        gestureRecorded = false;
    }

    /** Replaces the song through an edit that can be undone. */
    public void edit(UnaryOperator<MusicSong> change) {
        MusicSong next = change.apply(song);
        if (next.equals(song)) {
            return;
        }
        mergeKey = "";
        record();
        song = next;
    }

    /** An edit that merges with the previous one of the same key if it came moments ago, for typing and sliders. */
    public void editMerged(String key, UnaryOperator<MusicSong> change) {
        MusicSong next = change.apply(song);
        if (next.equals(song)) {
            return;
        }
        long now = System.nanoTime();
        if (key.isEmpty() || !key.equals(mergeKey) || now - mergeTime > MERGE_NANOS) {
            record();
        }
        mergeKey = key;
        mergeTime = now;
        song = next;
    }

    private void record() {
        if (inGesture) {
            if (gestureRecorded) {
                return;
            }
            gestureRecorded = true;
        }
        history.record(song);
    }

    /** @return false if there is nothing to undo */
    public boolean undo() {
        MusicSong previous = history.undo(song);
        mergeKey = "";
        if (previous == null) {
            return false;
        }
        song = previous;
        return true;
    }

    /** @return false if there is nothing to redo */
    public boolean redo() {
        MusicSong next = history.redo(song);
        mergeKey = "";
        if (next == null) {
            return false;
        }
        song = next;
        return true;
    }

    public MusicSong.Clip clip(String id) {
        for (MusicSong.Clip clip : song.clips()) {
            if (clip.id().equals(id)) {
                return clip;
            }
        }
        return null;
    }

    public MusicSong.Track track(String id) {
        if (MusicSong.MASTER.equals(id)) {
            return song.master();
        }
        for (MusicSong.Track track : song.tracks()) {
            if (track.id().equals(id)) {
                return track;
            }
        }
        return null;
    }

    /** Changes the song's settings, leaving its tracks, clips, placements and sections alone. */
    public void setSettings(String mergeAs, double bpm, int beatsPerBar, String key, String scale, boolean loop) {
        editMerged(mergeAs, current -> {
            MusicSong refitted = refitAudio(current, bpm);
            return new MusicSong(bpm, beatsPerBar, key, scale, current.chords(), current.barsPerChord(), loop, current.states(),
                    current.tracks(), refitted.clips(), refitted.placements(), current.sections(), current.playtest(), current.master());
        });
    }

    /**
     * Rescales audio clips and their placements for a new tempo. A recording plays at its own speed, so at a faster
     * tempo it covers more beats. Placements keep their start beats and play the same part of the recording.
     */
    static MusicSong refitAudio(MusicSong song, double bpm) {
        if (!(bpm > 0) || !(song.bpm() > 0) || bpm == song.bpm()) {
            return song;
        }
        double ratio = bpm / song.bpm();
        Set<String> audio = new HashSet<>();
        List<MusicSong.Clip> clips = new ArrayList<>();
        for (MusicSong.Clip clip : song.clips()) {
            if (clip.isAudio()) {
                audio.add(clip.id());
                clips.add(clip.withLength(clip.length() * ratio));
            } else {
                clips.add(clip);
            }
        }
        if (audio.isEmpty()) {
            return song;
        }
        List<MusicSong.Placement> placements = new ArrayList<>();
        for (MusicSong.Placement placement : song.placements()) {
            if (!audio.contains(placement.clip())) {
                placements.add(placement);
                continue;
            }
            MusicSong.Placement scaled = new MusicSong.Placement(placement.track(), placement.clip(), placement.beat(), placement.repeat(), placement.length() * ratio,
                    placement.above(), placement.below(), placement.outside(), placement.offset() * ratio, placement.volume(), placement.fadeIn() * ratio, placement.fadeOut() * ratio);
            placements.add(scaled);
        }
        return withParts(song, song.tracks(), clips, placements, song.sections());
    }

    /** Sets the chord degrees that generated melodies follow. */
    public void setChords(List<Integer> chords, int barsPerChord) {
        editMerged("chords", current -> new MusicSong(current.bpm(), current.beatsPerBar(), current.key(), current.scale(), List.copyOf(chords), barsPerChord,
                current.loop(), current.states(), current.tracks(), current.clips(), current.placements(), current.sections(), current.playtest(), current.master()));
    }

    public void setStates(String mergeAs, DataObject states) {
        editMerged(mergeAs, current -> new MusicSong(current.bpm(), current.beatsPerBar(), current.key(), current.scale(), current.chords(), current.barsPerChord(),
                current.loop(), states, current.tracks(), current.clips(), current.placements(), current.sections(), current.playtest(), current.master()));
    }

    /**
     * Sets how much of a track goes to a shared bus, adding the bus if needed. A send at zero with no keyframes is removed.
     *
     * @param mergeAs merges repeated edits into one undo step
     * @param bus {@link SongMigration#ROOM} or {@link SongMigration#ECHO}
     */
    public void setSharedSend(String mergeAs, String trackId, String bus, double amount) {
        editMerged(mergeAs, current -> {
            MusicSong withBus = amount > 0 ? SongMigration.withBus(current, bus) : current;
            List<MusicSong.Track> tracks = new ArrayList<>();
            for (MusicSong.Track track : withBus.tracks()) {
                tracks.add(track.id().equals(trackId) ? withSend(track, bus, amount) : track);
            }
            return withBus.withTracks(List.copyOf(tracks));
        });
    }

    private static MusicSong.Track withSend(MusicSong.Track track, String bus, double amount) {
        boolean keep = amount > 0 || track.automationFor(MusicSong.Automation.SEND_PREFIX + bus) != null;
        List<MusicSong.Send> sends = new ArrayList<>();
        boolean found = false;
        for (MusicSong.Send send : track.sends()) {
            if (!send.target().equals(bus)) {
                sends.add(send);
            } else if (keep) {
                sends.add(new MusicSong.Send(bus, amount));
                found = true;
            }
        }
        if (keep && !found) {
            sends.add(new MusicSong.Send(bus, amount));
        }
        return track.withSends(List.copyOf(sends));
    }

    /** A song with older generator links turned into keyframes, which plays the same. */
    public static MusicSong migrated(MusicSong original) {
        MusicSong song = SongMigration.migrated(original);
        List<MusicSong.Clip> clips = new ArrayList<>();
        boolean changed = false;
        for (MusicSong.Clip clip : song.clips()) {
            MusicSong.Clip migrated = NoteGenerator.migrateStateLink(clip);
            changed |= migrated != clip;
            clips.add(migrated);
        }
        return changed ? withParts(song, song.tracks(), List.copyOf(clips), song.placements(), song.sections()) : song;
    }

    private static MusicSong withParts(MusicSong current, List<MusicSong.Track> tracks, List<MusicSong.Clip> clips, List<MusicSong.Placement> placements, List<MusicSong.Section> sections) {
        return new MusicSong(current.bpm(), current.beatsPerBar(), current.key(), current.scale(), current.chords(), current.barsPerChord(), current.loop(),
                current.states(), List.copyOf(tracks), List.copyOf(clips), List.copyOf(placements), List.copyOf(sections), current.playtest(), current.master());
    }

    private static String unusedId(String base, Set<String> used) {
        int number = 1;
        while (used.contains(base + "_" + number)) {
            number++;
        }
        return base + "_" + number;
    }

    /** Adds an instrument and returns its id. */
    public String addTrack(String sound) {
        Set<String> used = new HashSet<>();
        for (MusicSong.Track track : song.tracks()) {
            used.add(track.id());
        }
        String id = unusedId("track", used);
        String name = "Track " + id.substring(id.lastIndexOf('_') + 1);
        List<MusicSong.Track> tracks = new ArrayList<>(song.tracks());
        tracks.add(new MusicSong.Track(id, name, sound, 1, MusicSequencer.DEFAULT_POLYPHONY, false));
        edit(current -> withParts(current, tracks, current.clips(), current.placements(), current.sections()));
        return id;
    }

    public void setTrack(String mergeAs, MusicSong.Track changed) {
        if (MusicSong.MASTER.equals(changed.id())) {
            editMerged(mergeAs, current -> current.withMaster(changed));
            return;
        }
        List<MusicSong.Track> tracks = new ArrayList<>(song.tracks());
        for (int i = 0; i < tracks.size(); i++) {
            if (tracks.get(i).id().equals(changed.id())) {
                tracks.set(i, changed);
            }
        }
        editMerged(mergeAs, current -> withParts(current, tracks, current.clips(), current.placements(), current.sections()));
    }

    /** Removes an instrument and everything placed on it. */
    /** Moves a track up or down the list by a number of rows, if there is room. */
    public void moveTrack(String id, int offset) {
        List<MusicSong.Track> tracks = new ArrayList<>(song.tracks());
        for (int i = 0; i < tracks.size(); i++) {
            if (tracks.get(i).id().equals(id)) {
                int target = i + offset;
                if (target < 0 || target >= tracks.size()) {
                    return;
                }
                tracks.add(target, tracks.remove(i));
                edit(current -> withParts(current, tracks, current.clips(), current.placements(), current.sections()));
                return;
            }
        }
    }

    public void removeTrack(String id) {
        List<MusicSong.Track> tracks = new ArrayList<>(song.tracks());
        tracks.removeIf(track -> track.id().equals(id));
        tracks.replaceAll(track -> {
            List<MusicSong.Send> sends = new ArrayList<>(track.sends());
            sends.removeIf(send -> send.target().equals(id));
            return (track.output().equals(id) ? track.withOutput("") : track).withSends(List.copyOf(sends));
        });
        List<MusicSong.Placement> placements = new ArrayList<>(song.placements());
        placements.removeIf(placement -> placement.track().equals(id));
        edit(current -> withParts(current, tracks, current.clips(), placements, current.sections()));
    }

    /** Adds an empty clip and returns its id. */
    public String addClip(double length) {
        Set<String> used = new HashSet<>();
        for (MusicSong.Clip clip : song.clips()) {
            used.add(clip.id());
        }
        String id = unusedId("clip", used);
        String name = "Clip " + id.substring(id.lastIndexOf('_') + 1);
        List<MusicSong.Clip> clips = new ArrayList<>(song.clips());
        clips.add(new MusicSong.Clip(id, name, length, List.of(), DataObject.EMPTY));
        edit(current -> withParts(current, current.tracks(), clips, current.placements(), current.sections()));
        return id;
    }

    /**
     * Adds a clip that plays a recording and returns its id.
     *
     * @param recording the recording's id
     * @param seconds how long the recording is
     */
    public String addAudioClip(String recording, String name, double seconds) {
        Set<String> used = new HashSet<>();
        for (MusicSong.Clip clip : song.clips()) {
            used.add(clip.id());
        }
        String id = unusedId("audio", used);
        List<MusicSong.Clip> clips = new ArrayList<>(song.clips());
        clips.add(MusicSong.Clip.ofAudio(id, name, recording, Math.max(1e-3, seconds * song.bpm() / 60)));
        edit(current -> withParts(current, current.tracks(), clips, current.placements(), current.sections()));
        return id;
    }

    /** Copies a clip so it can be changed separately, and returns the new id. */
    public String duplicateClip(String id) {
        MusicSong.Clip source = clip(id);
        Set<String> used = new HashSet<>();
        for (MusicSong.Clip clip : song.clips()) {
            used.add(clip.id());
        }
        String copy = unusedId("clip", used);
        List<MusicSong.Clip> clips = new ArrayList<>(song.clips());
        clips.add(source.copiedAs(copy, source.name() + " copy"));
        edit(current -> withParts(current, current.tracks(), clips, current.placements(), current.sections()));
        return copy;
    }

    public void setClip(String mergeAs, MusicSong.Clip changed) {
        List<MusicSong.Clip> clips = new ArrayList<>(song.clips());
        for (int i = 0; i < clips.size(); i++) {
            if (clips.get(i).id().equals(changed.id())) {
                clips.set(i, changed);
            }
        }
        editMerged(mergeAs, current -> withParts(current, current.tracks(), clips, current.placements(), current.sections()));
    }

    /** Replaces a clip's notes. */
    public void setNotes(String clipId, List<MusicSong.Note> notes) {
        MusicSong.Clip clip = clip(clipId);
        if (clip == null) {
            return;
        }
        MusicSong.Clip changed = new MusicSong.Clip(clip.id(), clip.name(), clip.length(), List.copyOf(notes), clip.melody(), clip.automation());
        List<MusicSong.Clip> clips = new ArrayList<>(song.clips());
        clips.set(clips.indexOf(clip), changed);
        edit(current -> withParts(current, current.tracks(), clips, current.placements(), current.sections()));
    }

    /**
     * Sets how long a clip's loop is. Its placements keep their lengths on the timeline, so a shorter loop repeats to fill
     * them and a longer one is cut off.
     */
    public void setClipLength(String clipId, double length) {
        MusicSong.Clip clip = clip(clipId);
        if (clip == null || clip.isAudio() || !(length > 0)) {
            return;
        }
        List<MusicSong.Placement> placements = new ArrayList<>();
        for (MusicSong.Placement placement : song.placements()) {
            placements.add(placement.clip().equals(clipId) ? placement.withSpan(placement.span(clip.length())) : placement);
        }
        List<MusicSong.Clip> clips = new ArrayList<>(song.clips());
        clips.set(clips.indexOf(clip), clip.withLength(length));
        edit(current -> withParts(current, current.tracks(), clips, placements, current.sections()));
    }

    /**
     * Sets how long a placement lasts on the timeline.
     *
     * @param linked whether the clip's loop changes with it. Other placements of the clip keep their lengths.
     */
    public void resizePlacement(int index, double span, boolean linkedRequested) {
        MusicSong.Placement target = song.placements().get(index);
        MusicSong.Clip clip = clip(target.clip());
        if (clip == null || !(span > 0)) {
            return;
        }
        boolean linked = linkedRequested && !clip.isAudio();
        List<MusicSong.Placement> placements = new ArrayList<>();
        for (int i = 0; i < song.placements().size(); i++) {
            MusicSong.Placement placement = song.placements().get(i);
            if (i == index) {
                placements.add(placement.withSpan(span));
            } else {
                placements.add(linked && placement.clip().equals(target.clip()) ? placement.withSpan(placement.span(clip.length())) : placement);
            }
        }
        List<MusicSong.Clip> clips = new ArrayList<>(song.clips());
        if (linked) {
            clips.set(clips.indexOf(clip), clip.withLength(span));
        }
        edit(current -> withParts(current, current.tracks(), clips, placements, current.sections()));
    }

    /**
     * Cuts a placement in two at a song beat. Both halves keep playing the same notes.
     *
     * @return the index of the second half, or -1 if the beat isn't inside it
     */
    public int splitPlacement(int index, double at) {
        MusicSong.Placement placement = song.placements().get(index);
        MusicSong.Clip clip = clip(placement.clip());
        if (clip == null) {
            return -1;
        }
        double end = placement.beat() + placement.span(clip.length());
        if (at <= placement.beat() + 1e-6 || at >= end - 1e-6) {
            return -1;
        }
        List<MusicSong.Placement> placements = new ArrayList<>(song.placements());
        MusicSong.Placement first = placement.trimmed(placement.beat(), placement.offset(), at - placement.beat());
        MusicSong.Placement second = placement.trimmed(at, placement.offset() + at - placement.beat(), end - at);
        placements.set(index, first.withLevel(placement.volume(), Math.min(placement.fadeIn(), at - placement.beat()), 0));
        placements.add(index + 1, second.withLevel(placement.volume(), 0, Math.min(placement.fadeOut(), end - at)));
        edit(current -> withParts(current, current.tracks(), current.clips(), placements, current.sections()));
        return index + 1;
    }

    /** Moves a placement's left edge to a song beat, keeping its notes where they are in the song. */
    public void trimPlacement(int index, double beat) {
        MusicSong.Placement placement = song.placements().get(index);
        MusicSong.Clip clip = clip(placement.clip());
        if (clip == null) {
            return;
        }
        double end = placement.beat() + placement.span(clip.length());
        double start = Math.max(Math.max(0, placement.origin()), Math.min(end - 1e-3, beat));
        setPlacement(index, placement.trimmed(start, start - placement.origin(), end - start));
    }

    /** Replaces the editor's playtest script. */
    public void setPlaytest(String mergeAs, List<MusicSong.StateCurve> script) {
        editMerged(mergeAs, current -> current.withPlaytest(List.copyOf(script)));
    }

    /** Removes a clip and everywhere it is placed. */
    public void removeClip(String id) {
        List<MusicSong.Clip> clips = new ArrayList<>(song.clips());
        clips.removeIf(clip -> clip.id().equals(id));
        List<MusicSong.Placement> placements = new ArrayList<>(song.placements());
        placements.removeIf(placement -> placement.clip().equals(id));
        edit(current -> withParts(current, current.tracks(), clips, placements, current.sections()));
    }

    /** Places a clip on a track and returns the placement's index. */
    public int place(String track, String clip, double beat) {
        List<MusicSong.Placement> placements = new ArrayList<>(song.placements());
        placements.add(new MusicSong.Placement(track, clip, Math.max(0, beat), 1, DataObject.EMPTY, DataObject.EMPTY));
        edit(current -> withParts(current, current.tracks(), current.clips(), placements, current.sections()));
        return placements.size() - 1;
    }

    /** Replaces a placement, merging repeated changes under the same key into one undo step. */
    public void setPlacement(String mergeAs, int index, MusicSong.Placement changed) {
        editMerged(mergeAs, current -> {
            List<MusicSong.Placement> placements = new ArrayList<>(current.placements());
            placements.set(index, changed);
            return withParts(current, current.tracks(), current.clips(), placements, current.sections());
        });
    }

    public void setPlacement(int index, MusicSong.Placement changed) {
        List<MusicSong.Placement> placements = new ArrayList<>(song.placements());
        placements.set(index, changed);
        edit(current -> withParts(current, current.tracks(), current.clips(), placements, current.sections()));
    }

    public void removePlacement(int index) {
        List<MusicSong.Placement> placements = new ArrayList<>(song.placements());
        placements.remove(index);
        edit(current -> withParts(current, current.tracks(), current.clips(), placements, current.sections()));
    }

    /** Adds a section with an unused name. */
    public void addSection(int bar, int bars) {
        Set<String> used = new HashSet<>();
        for (MusicSong.Section section : song.sections()) {
            used.add(section.name());
        }
        String name = unusedId("section", used);
        List<MusicSong.Section> sections = new ArrayList<>(song.sections());
        sections.add(new MusicSong.Section(name, Math.max(0, bar), Math.max(1, bars), "", List.of()));
        edit(current -> withParts(current, current.tracks(), current.clips(), current.placements(), sections));
    }

    /** Changes a section. A new name is carried to every jump that points at it. */
    public void setSection(String mergeAs, int index, MusicSong.Section changed) {
        String oldName = song.sections().get(index).name();
        List<MusicSong.Section> sections = new ArrayList<>(song.sections());
        sections.set(index, changed);
        if (!oldName.equals(changed.name())) {
            retarget(sections, oldName, changed.name());
        }
        editMerged(mergeAs, current -> withParts(current, current.tracks(), current.clips(), current.placements(), sections));
    }

    /** Removes a section and every jump to it. */
    public void removeSection(int index) {
        String name = song.sections().get(index).name();
        List<MusicSong.Section> sections = new ArrayList<>(song.sections());
        sections.remove(index);
        retarget(sections, name, "");
        edit(current -> withParts(current, current.tracks(), current.clips(), current.placements(), sections));
    }

    private static void retarget(List<MusicSong.Section> sections, String from, String to) {
        for (int i = 0; i < sections.size(); i++) {
            MusicSong.Section section = sections.get(i);
            List<MusicSong.Branch> branches = new ArrayList<>();
            for (MusicSong.Branch branch : section.branches()) {
                if (!branch.to().equals(from)) {
                    branches.add(branch);
                } else if (!to.isEmpty()) {
                    branches.add(new MusicSong.Branch(to, branch.above(), branch.below(), branch.outside(), branch.timing(), branch.stinger(), branch.stingerTrack(), branch.fade()));
                }
            }
            sections.set(i, new MusicSong.Section(section.name(), section.bar(), section.bars(), section.next().equals(from) ? to : section.next(), branches));
        }
    }
}
