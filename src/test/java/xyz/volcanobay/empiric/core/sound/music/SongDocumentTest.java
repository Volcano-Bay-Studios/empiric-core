package xyz.volcanobay.empiric.core.sound.music;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.data.value.DataObject;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SongDocumentTest {

    private static SongDocument document() {
        return new SongDocument(SongDocument.starter("test:tone"));
    }

    @Test
    void theStarterSongIsValid() {
        new SongComposition(SongDocument.starter("test:tone"));
    }

    @Test
    void editsUndoAndRedo() {
        SongDocument document = document();
        assertFalse(document.isDirty());
        document.setNotes("clip_1", List.of(new MusicSong.Note(0, 1, 60, 0.7)));
        assertTrue(document.isDirty());
        assertTrue(document.undo());
        assertTrue(document.clip("clip_1").notes().isEmpty());
        assertFalse(document.isDirty());
        assertTrue(document.redo());
        assertEquals(1, document.clip("clip_1").notes().size());
    }

    @Test
    void aGestureIsOneUndoStep() {
        SongDocument document = document();
        document.beginGesture();
        for (int i = 1; i < 5; i++) {
            document.setNotes("clip_1", List.of(new MusicSong.Note(i, 1, 60, 0.7)));
        }
        document.endGesture();
        assertTrue(document.undo());
        assertTrue(document.clip("clip_1").notes().isEmpty());
        assertFalse(document.undo());
    }

    @Test
    void editsWithoutAMergeKeyStaySeparate() {
        SongDocument document = document();
        MusicSong.Track track = document.track("track_1");
        document.setTrack("", new MusicSong.Track(track.id(), "One", track.sound(), track.volume(), track.polyphony(), track.muted()));
        document.setTrack("", new MusicSong.Track(track.id(), "Two", track.sound(), track.volume(), track.polyphony(), track.muted()));
        assertTrue(document.undo());
        assertEquals("One", document.track("track_1").name());
    }

    @Test
    void removingATrackOrClipRemovesItsPlacements() {
        SongDocument document = document();
        String clip = document.addClip(8);
        String track = document.addTrack("test:tone");
        document.place(track, clip, 16);
        assertEquals(2, document.song().placements().size());
        document.removeClip(clip);
        assertNull(document.clip(clip));
        assertEquals(1, document.song().placements().size());
        document.removeTrack("track_1");
        assertTrue(document.song().placements().isEmpty());
        new SongComposition(document.song());
    }

    @Test
    void sectionRenamesAndRemovalsKeepJumpsValid() {
        SongDocument document = document();
        document.addSection(0, 2);
        document.addSection(2, 2);
        MusicSong.Section first = document.song().sections().get(0);
        MusicSong.Branch branch = new MusicSong.Branch("section_2", DataObject.EMPTY, DataObject.EMPTY);
        document.setSection("a", 0, new MusicSong.Section(first.name(), first.bar(), first.bars(), "section_2", List.of(branch)));
        MusicSong.Section second = document.song().sections().get(1);
        document.setSection("b", 1, new MusicSong.Section("fight", second.bar(), second.bars(), "", List.of()));
        assertEquals("fight", document.song().sections().get(0).next());
        assertEquals("fight", document.song().sections().get(0).branches().getFirst().to());
        new SongComposition(document.song());
        document.removeSection(1);
        assertEquals("", document.song().sections().get(0).next());
        assertTrue(document.song().sections().get(0).branches().isEmpty());
        new SongComposition(document.song());
    }

    @Test
    void movingATrackKeepsItsClipsAndStopsAtTheEnds() {
        SongDocument document = new SongDocument(SongDocument.starter("x"));
        String first = document.song().tracks().getFirst().id();
        String added = document.addTrack("x");
        int placements = document.song().placements().size();
        document.moveTrack(added, -1);
        org.junit.jupiter.api.Assertions.assertEquals(added, document.song().tracks().getFirst().id());
        org.junit.jupiter.api.Assertions.assertEquals(first, document.song().tracks().get(1).id());
        org.junit.jupiter.api.Assertions.assertEquals(placements, document.song().placements().size());
        document.moveTrack(added, -1);
        org.junit.jupiter.api.Assertions.assertEquals(added, document.song().tracks().getFirst().id());
    }
}
