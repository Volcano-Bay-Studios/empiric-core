package xyz.volcanobay.empiric.core.sound.music;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.data.DataException;
import xyz.volcanobay.empiric.core.data.TestJson;
import xyz.volcanobay.empiric.core.data.value.DataObject;
import xyz.volcanobay.empiric.core.sound.SoundDefinition;
import xyz.volcanobay.empiric.core.sound.SoundNodeRegistry;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MusicSongTest {

    private static final SoundDefinition TONE = SoundDefinition.builder().input("frequency", 20, 8000, 440)
            .node("o", "empiric:sine", n -> n.set("frequency", "$frequency")).output("o").build(SoundNodeRegistry.withBuiltins());
    private static final MusicSong.Track TRACK = new MusicSong.Track("t", "T", "x", 1, 16, false);

    private static final class Notes implements MusicBackend<Integer> {

        private final List<Integer> pitches = new ArrayList<>();
        private final List<Long> starts = new ArrayList<>();

        @Override
        public long position() {
            return 0;
        }

        @Override
        public Integer start(SoundDefinition definition, long seed, float frequency, float velocity, long sample, long length) {
            pitches.add((int) Math.round(Pitch.note(frequency)));
            starts.add(sample);
            return pitches.size();
        }

        @Override
        public void release(Integer voice, long sample) {
        }
    }

    private static DataObject object(String json) {
        return TestJson.read(TestJson.specs(), DataObject.class, json);
    }

    private static MusicSong.Clip clip(String id, double length, int... pitches) {
        List<MusicSong.Note> notes = new ArrayList<>();
        for (int i = 0; i < pitches.length; i++) {
            notes.add(new MusicSong.Note(i, 0.5, pitches[i], 1));
        }
        return new MusicSong.Clip(id, id, length, notes, DataObject.EMPTY);
    }

    private static MusicSong.Placement place(String clip, double beat, int repeat) {
        return new MusicSong.Placement("t", clip, beat, repeat, DataObject.EMPTY, DataObject.EMPTY);
    }

    private static MusicSong song(List<MusicSong.Clip> clips, List<MusicSong.Placement> placements, List<MusicSong.Section> sections, boolean loop) {
        return new MusicSong(120, 4, "A3", "minor", List.of(0, 2), 1, loop, DataObject.EMPTY, List.of(TRACK), clips, placements, sections);
    }

    private static Notes play(MusicSong song, int bars, float danger) {
        Notes notes = new Notes();
        MusicSequencer<Integer> sequencer = new MusicSequencer<>(notes, new MusicClock(song.bpm(), 0), new SongComposition(song), id -> TONE, 1, song.beatsPerBar(), 96000L * bars - 1, 96000L * bars);
        sequencer.setState("danger", danger);
        sequencer.pump();
        return notes;
    }

    @Test
    void clipsPlayWhereTheyArePlacedAndRepeat() {
        Notes notes = play(song(List.of(clip("a", 2, 60)), List.of(place("a", 4, 3)), List.of(), false), 3, 0);
        assertEquals(List.of(60, 60, 60), notes.pitches);
        assertEquals(List.of(96000L, 144000L, 192000L), notes.starts);
    }

    @Test
    void aSongLoopsOrEnds() {
        MusicSong.Clip bar = clip("a", 4, 60);
        assertEquals(3, play(song(List.of(bar), List.of(place("a", 0, 1)), List.of(), true), 3, 0).pitches.size());
        assertEquals(1, play(song(List.of(bar), List.of(place("a", 0, 1)), List.of(), false), 3, 0).pitches.size());
    }

    @Test
    void placementsCanDependOnState() {
        MusicSong.Placement loud = new MusicSong.Placement("t", "a", 0, 1, object("{'danger': 0.5}"), DataObject.EMPTY);
        MusicSong song = song(List.of(clip("a", 4, 60)), List.of(loud), List.of(), false);
        assertTrue(play(song, 1, 0.2f).pitches.isEmpty());
        assertEquals(1, play(song, 1, 0.8f).pitches.size());
    }

    @Test
    void sectionsBranchOnState() {
        List<MusicSong.Clip> clips = List.of(clip("calm", 4, 60), clip("fight", 4, 72));
        List<MusicSong.Placement> placements = List.of(place("calm", 0, 1), place("fight", 4, 1));
        List<MusicSong.Section> sections = List.of(
                new MusicSong.Section("calm", 0, 1, "calm", List.of(new MusicSong.Branch("fight", object("{'danger': 0.5}"), DataObject.EMPTY))),
                new MusicSong.Section("fight", 1, 1, "fight", List.of()));
        MusicSong song = song(clips, placements, sections, true);
        assertEquals(List.of(60, 60, 60), play(song, 3, 0).pitches);
        assertEquals(List.of(60, 72, 72), play(song, 3, 1).pitches);
    }

    @Test
    void aBranchCanJumpAtTheNextBarWithAStinger() {
        List<MusicSong.Clip> clips = List.of(clip("calm", 4, 60), clip("fight", 4, 72), clip("hit", 4, 84));
        List<MusicSong.Placement> placements = List.of(place("calm", 0, 4), place("fight", 16, 1));
        MusicSong.Branch branch = new MusicSong.Branch("fight", object("{'danger': 0.5}"), DataObject.EMPTY)
                .withTransition(MusicSong.Branch.NEXT_BAR, "hit", TRACK.id(), 0);
        List<MusicSong.Section> sections = List.of(
                new MusicSong.Section("calm", 0, 4, "calm", List.of(branch)),
                new MusicSong.Section("fight", 4, 1, "fight", List.of()));
        MusicSong song = song(clips, placements, sections, true);
        assertEquals(List.of(60, 60, 60), play(song, 3, 0).pitches);
        assertEquals(List.of(60, 72, 84, 72), play(song, 3, 1).pitches);
    }

    @Test
    void generatedMelodiesStayInRangeAndRepeat() {
        MusicSong.Clip generated = new MusicSong.Clip("m", "m", 4, List.of(), object("{'low': 0, 'high': 4, 'start': 2, 'chance': 1}"));
        MusicSong song = new MusicSong(120, 4, "A3", "minor", List.of(0), 1, true, DataObject.EMPTY, List.of(TRACK), List.of(generated), List.of(place("m", 0, 8)), List.of());
        Notes first = play(song, 8, 0);
        assertTrue(first.pitches.size() > 16);
        assertEquals(first.pitches, play(song, 8, 0).pitches);
        for (int pitch : first.pitches) {
            assertTrue(pitch >= 57 && pitch <= 69, "pitch " + pitch);
        }
    }

    @Test
    void aNegativeLiftMovesGeneratedNotesDown() {
        MusicSong.Clip plain = new MusicSong.Clip("m", "m", 4, List.of(), object("{'low': 0, 'high': 4, 'start': 2, 'chance': 1}"));
        MusicSong.Clip lowered = new MusicSong.Clip("m", "m", 4, List.of(), object("{'low': 0, 'high': 4, 'start': 2, 'chance': 1, 'lift': -7}"));
        int plainTop = java.util.Collections.max(play(generatedSong(plain), 4, 0).pitches);
        int loweredTop = java.util.Collections.max(play(generatedSong(lowered), 4, 0).pitches);
        assertTrue(loweredTop < plainTop, plainTop + " became " + loweredTop);
    }

    private static MusicSong generatedSong(MusicSong.Clip clip) {
        return song(List.of(clip), List.of(place("m", 0, 4)), List.of(), false);
    }

    @Test
    void playbackCanStartPartwayThroughABar() {
        List<MusicSong.Note> written = List.of(new MusicSong.Note(0, 1, 60, 0.7), new MusicSong.Note(1, 1, 61, 0.7), new MusicSong.Note(2, 1, 62, 0.7), new MusicSong.Note(3, 1, 63, 0.7));
        MusicSong.Clip clip = new MusicSong.Clip("a", "a", 4, written, DataObject.EMPTY);
        SongComposition composition = new SongComposition(song(List.of(clip), List.of(place("a", 0, 1)), List.of(), false));
        composition.skipBefore(2);
        Notes notes = new Notes();
        new MusicSequencer<>(notes, new MusicClock(120, 0), composition, id -> TONE, 1, 4, 96000, 1000000).pump();
        assertEquals(List.of(62, 63), notes.pitches);
    }

    @Test
    void songsSurviveJsonWithDefaults() {
        MusicSong read = TestJson.read(TestJson.specs(), MusicSong.class, "{'bpm': 90, 'tracks': [{'id': 't', 'sound': 'x'}], 'clips': [{'id': 'a', 'notes': [{'beat': 1, 'pitch': 64}]}], 'placements': [{'track': 't', 'clip': 'a'}]}");
        assertEquals(90, read.bpm());
        assertEquals(4, read.beatsPerBar());
        assertEquals("major", read.scale());
        assertTrue(read.loop());
        assertEquals(1, read.tracks().getFirst().volume());
        assertEquals(16, read.tracks().getFirst().polyphony());
        assertEquals(4, read.clips().getFirst().length());
        assertEquals(1, read.clips().getFirst().notes().getFirst().length());
        assertEquals(0.7, read.clips().getFirst().notes().getFirst().velocity());
        assertEquals(1, read.placements().getFirst().repeat());
        new SongComposition(read);
    }

    @Test
    void mistakesAreReported() {
        assertThrows(DataException.class, () -> new SongComposition(song(List.of(), List.of(place("nope", 0, 1)), List.of(), true)));
        MusicSong badTarget = song(List.of(), List.of(), List.of(new MusicSong.Section("a", 0, 1, "nope", List.of())), true);
        DataException error = assertThrows(DataException.class, () -> new SongComposition(badTarget));
        assertTrue(error.getMessage().contains("nope"));
    }

    @Test
    void midiKeepsNotesTempoAndMeter() {
        List<MusicSong.Note> written = List.of(new MusicSong.Note(0, 1, 60, 1), new MusicSong.Note(0.5, 0.25, 64, 0.5), new MusicSong.Note(5, 2, 67, 0.75));
        MusicSong.Clip clip = new MusicSong.Clip("a", "Lead", 8, written, DataObject.EMPTY);
        MusicSong source = new MusicSong(93, 3, "C4", "major", List.of(0), 1, true, DataObject.EMPTY, List.of(new MusicSong.Track("t", "Lead", "x", 1, 16, false)), List.of(clip), List.of(place("a", 3, 2)), List.of());
        MidiSongFile.Import imported = MidiSongFile.read(MidiSongFile.write(source), "empiric:music/pluck");
        MusicSong song = imported.song();
        assertEquals(93, song.bpm(), 0.01);
        assertEquals(3, song.beatsPerBar());
        assertEquals("Lead", song.tracks().getFirst().name());
        assertEquals("empiric:music/pluck", song.tracks().getFirst().sound());
        List<MusicSong.Note> notes = song.clips().getFirst().notes();
        assertEquals(6, notes.size());
        assertEquals(3, notes.get(0).beat(), 1e-3);
        assertEquals(60, notes.get(0).pitch());
        assertEquals(1, notes.get(0).length(), 1e-3);
        assertEquals(0.5, notes.get(1).velocity(), 0.01);
        assertEquals(16, notes.get(5).beat(), 1e-3);
        assertTrue(imported.warnings().isEmpty());
        new SongComposition(song);
    }

    @Test
    void midiExportUsesKeyframedGeneratorSettings() {
        DataObject melody = object("{'low': 0, 'high': 4, 'start': 2, 'chance': 1}");
        MusicSong.Clip plain = new MusicSong.Clip("m", "m", 4, List.of(), melody);
        MusicSong.Clip lifted = new MusicSong.Clip("m", "m", 4, List.of(), melody,
                List.of(new MusicSong.Automation("lift", "", 0, 14, List.of(new MusicSong.Point(0, 7)))));
        int plainTop = topExportedPitch(plain);
        int liftedTop = topExportedPitch(lifted);
        assertTrue(liftedTop > plainTop, plainTop + " became " + liftedTop);
    }

    private static int topExportedPitch(MusicSong.Clip clip) {
        MusicSong song = song(List.of(clip), List.of(place("m", 0, 2)), List.of(), false);
        int top = 0;
        for (MusicSong.Clip imported : MidiSongFile.read(MidiSongFile.write(song), "x").song().clips()) {
            for (MusicSong.Note note : imported.notes()) {
                top = Math.max(top, note.pitch());
            }
        }
        return top;
    }

    @Test
    void midiReadsRunningStatusAndZeroVelocityNoteOffs() {
        byte[] body = {0, (byte) 0x90, 60, 100, 96, 60, 0, 0, 62, 80, 48, 62, 0, 0, (byte) 0xFF, 0x2F, 0};
        byte[] file = new byte[14 + 8 + body.length];
        System.arraycopy(new byte[]{'M', 'T', 'h', 'd', 0, 0, 0, 6, 0, 0, 0, 1, 0, 96, 'M', 'T', 'r', 'k', 0, 0, 0, (byte) body.length}, 0, file, 0, 22);
        System.arraycopy(body, 0, file, 22, body.length);
        List<MusicSong.Note> notes = MidiSongFile.read(file, "x").song().clips().getFirst().notes();
        assertEquals(2, notes.size());
        assertEquals(1, notes.get(0).length(), 1e-9);
        assertEquals(1, notes.get(1).beat(), 1e-9);
        assertEquals(0.5, notes.get(1).length(), 1e-9);
        assertEquals(62, notes.get(1).pitch());
    }

    @Test
    void damagedMidiIsRefused() {
        assertThrows(DataException.class, () -> MidiSongFile.read(new byte[]{1, 2, 3}, "x"));
        byte[] valid = MidiSongFile.write(song(List.of(clip("a", 4, 60)), List.of(place("a", 0, 1)), List.of(), true));
        byte[] cut = java.util.Arrays.copyOf(valid, valid.length - 6);
        assertThrows(DataException.class, () -> MidiSongFile.read(cut, "x"));
    }

    @Test
    void exportSaysWhatItLoses() {
        MusicSong.Clip generated = new MusicSong.Clip("m", "Solo", 4, List.of(), object("{'chance': 1}"));
        List<String> warnings = MidiSongFile.exportWarnings(song(List.of(generated), List.of(place("m", 0, 1)), List.of(), true));
        assertFalse(warnings.isEmpty());
        assertTrue(warnings.getFirst().contains("Solo"));
    }
}
