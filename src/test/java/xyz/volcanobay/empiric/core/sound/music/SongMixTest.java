package xyz.volcanobay.empiric.core.sound.music;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.data.value.DataObject;
import xyz.volcanobay.empiric.core.sound.SoundDefinition;
import xyz.volcanobay.empiric.core.sound.SoundNodeRegistry;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SongMixTest {

    private static final SoundDefinition TONE = SoundDefinition.builder().input("frequency", 20, 8000, 440)
            .node("o", "empiric:sine", n -> n.set("frequency", "$frequency")).output("o").build(SoundNodeRegistry.withBuiltins());

    private record Played(String sound, long sample) {
    }

    private static final class Recording implements MusicBackend<Integer> {

        private final List<Played> notes = new ArrayList<>();
        private final List<MusicMix> mixes = new ArrayList<>();
        private long position;

        @Override
        public long position() {
            return position;
        }

        @Override
        public Integer start(SoundDefinition definition, long seed, float frequency, float velocity, long sample, long length) {
            notes.add(new Played("", sample));
            return notes.size();
        }

        @Override
        public void release(Integer voice, long sample) {
        }

        @Override
        public void mix(Integer voice, MusicMix mix) {
            mixes.add(mix);
        }
    }

    private static MusicSong.Note note(double beat, int pitch) {
        return new MusicSong.Note(beat, 0.5, pitch, 0.7);
    }

    private static MusicSong song(MusicSong.Track track, MusicSong.Clip clip, MusicSong.Placement... placements) {
        return new MusicSong(120, 4, "C4", "major", List.of(0), 1, false, DataObject.EMPTY, List.of(track), List.of(clip), List.of(placements), List.of());
    }

    private static List<Double> beats(MusicSong song, int bars) {
        MusicClock clock = new MusicClock(song.bpm(), 0);
        Recording backend = new Recording();
        long lookahead = bars * 96000L - 1;
        MusicSequencer<Integer> sequencer = new MusicSequencer<>(backend, clock, new SongComposition(song), id -> TONE, 1, song.beatsPerBar(), lookahead, lookahead);
        sequencer.pump();
        List<Double> beats = new ArrayList<>();
        for (Played played : backend.notes) {
            beats.add(Math.round(clock.beatAt(played.sample()) * 1000) / 1000.0);
        }
        return beats;
    }

    @Test
    void trimmedPlacementsKeepTheirNotesInPlace() {
        MusicSong.Track track = new MusicSong.Track("t", "T", "s", 1, 4, false);
        MusicSong.Clip clip = new MusicSong.Clip("c", "C", 4, List.of(note(0, 60), note(2, 62)), DataObject.EMPTY);
        SongDocument document = new SongDocument(song(track, clip, new MusicSong.Placement("t", "c", 0, 1, 8, DataObject.EMPTY, DataObject.EMPTY, DataObject.EMPTY)));
        List<Double> whole = beats(document.song(), 2);
        assertEquals(List.of(0.0, 2.0, 4.0, 6.0), whole);
        assertEquals(1, document.splitPlacement(0, 3));
        assertEquals(whole, beats(document.song(), 2));
        assertEquals(3, document.song().placements().get(1).offset());
        document.trimPlacement(0, 1);
        assertEquals(List.of(2.0, 4.0, 6.0), beats(document.song(), 2));
    }

    @Test
    void automationAndGameStatesChangeTheMix() {
        MusicSong.Track plain = new MusicSong.Track("t", "T", "s", 0.5, 4, false).withMix(new MusicSong.Mix(0.25, 0.5, 0, 1, 1));
        assertEquals(0.25f, plain.mixAt(0, name -> 0).pan());
        MusicSong.Track drawn = plain.withAutomation(List.of(new MusicSong.Automation("volume", "", 0, 1,
                List.of(new MusicSong.Point(0, 0), new MusicSong.Point(4, 1)))));
        assertEquals(1f, drawn.mixAt(2, name -> 0).gain(), 1e-6);
        MusicSong.Track linked = plain.withAutomation(List.of(new MusicSong.Automation("treble", "danger", 1, 0.2, List.of())));
        assertEquals(0.6f, linked.mixAt(0, name -> 0.5).treble(), 1e-6);
    }

    @Test
    void aDrumKitChoosesItsSoundByPitch() {
        MusicSong.Track kit = new MusicSong.Track("t", "Kit", "", 1, 4, false).withPads(List.of(new MusicSong.Pad(36, "Kick", "kick", 1), new MusicSong.Pad(38, "Snare", "snare", 0.5)));
        MusicSong.Clip clip = new MusicSong.Clip("c", "C", 4, List.of(note(0, 36), note(1, 38), note(2, 99)), DataObject.EMPTY);
        MusicSong song = song(kit, clip, new MusicSong.Placement("t", "c", 0, 1, DataObject.EMPTY, DataObject.EMPTY));
        assertEquals(List.of(0.0, 1.0), beats(song, 1));
        assertTrue(new SongComposition(song).polyphony().containsKey("kick"));
    }

    @Test
    void recordedNotesLastAsLongAsTheKeyIsHeld() {
        NoteRecorder recorder = new NoteRecorder();
        recorder.press(60, 0.8, 1.5, 9.5);
        recorder.press(60, 0.1, 3, 11);
        MusicSong.Note note = recorder.release(60, 11.5);
        assertEquals(1.5, note.beat());
        assertEquals(2, note.length());
        assertEquals(0.8, note.velocity());
        assertNull(recorder.release(60, 12));
    }
}
