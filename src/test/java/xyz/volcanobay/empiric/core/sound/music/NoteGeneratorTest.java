package xyz.volcanobay.empiric.core.sound.music;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.data.tree.DataNode;
import xyz.volcanobay.empiric.core.data.value.DataObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NoteGeneratorTest {

    private static final NoteGenerator.Harmony HARMONY = new NoteGenerator.Harmony(Scale.MINOR, 57, 4, List.of(0, 5, 2, 6), 2);

    private static NoteGenerator.Settings settings(String style, Object... pairs) {
        DataNode node = DataNode.object();
        node.put("style", DataNode.of(style));
        for (int i = 0; i < pairs.length; i += 2) {
            Object value = pairs[i + 1];
            if (value instanceof String text) {
                node.put((String) pairs[i], DataNode.of(text));
            } else if (value instanceof Integer number) {
                node.put((String) pairs[i], DataNode.of(number));
            } else {
                node.put((String) pairs[i], DataNode.of((Double) value));
            }
        }
        return NoteGenerator.Settings.read("clip", DataObject.of(node));
    }

    private static Set<Integer> chordClasses(int chord, int size) {
        Set<Integer> classes = new HashSet<>();
        for (int note : Scale.MINOR.chord(57, chord, size)) {
            classes.add(Math.floorMod(note, 12));
        }
        return classes;
    }

    @Test
    void melodiesLandOnChordNotesOnStrongBeats() {
        NoteGenerator.Settings melody = settings("melody", "low", 3, "high", 13, "density", 0.6, "tension", 0.0);
        for (int pass = 0; pass < 8; pass++) {
            double start = pass * 8.0;
            for (MusicSong.Note note : NoteGenerator.generate(melody, "clip", HARMONY, start, 8, pass, 0)) {
                boolean bar = Math.abs(note.beat() % 4) < 1e-9;
                if (bar) {
                    assertTrue(chordClasses(HARMONY.chordAt(start + note.beat()), 3).contains(Math.floorMod(note.pitch(), 12)), "pitch " + note.pitch() + " at " + note.beat());
                }
            }
        }
    }

    @Test
    void melodiesMostlyMoveByStep() {
        NoteGenerator.Settings melody = settings("melody", "low", 0, "high", 14, "density", 0.7);
        List<MusicSong.Note> notes = NoteGenerator.generate(melody, "clip", HARMONY, 0, 32, 0, 0);
        int small = 0;
        for (int i = 1; i < notes.size(); i++) {
            if (Math.abs(notes.get(i).pitch() - notes.get(i - 1).pitch()) <= 5) {
                small++;
            }
        }
        assertTrue(small >= (notes.size() - 1) * 0.7, small + " of " + notes.size());
    }

    @Test
    void aRepeatedPhraseKeepsItsRhythm() {
        NoteGenerator.Settings melody = settings("melody", "form", "AABA", "variation", 0.0, "density", 0.5, "motif", 2);
        List<Double> first = beats(NoteGenerator.generate(melody, "clip", HARMONY, 0, 8, 0, 0));
        List<Double> second = beats(NoteGenerator.generate(melody, "clip", HARMONY, 8, 8, 1, 0));
        assertEquals(first, second);
    }

    @Test
    void moreDensityOnlyAddsSteps() {
        Set<Double> sparse = new HashSet<>(beats(NoteGenerator.generate(settings("arpeggio", "density", 0.3), "clip", HARMONY, 0, 8, 0, 0)));
        Set<Double> busy = new HashSet<>(beats(NoteGenerator.generate(settings("arpeggio", "density", 0.8), "clip", HARMONY, 0, 8, 0, 0)));
        assertTrue(busy.containsAll(sparse));
        assertTrue(busy.size() > sparse.size());
    }

    @Test
    void euclideanRhythmsSpreadPulsesEvenly() {
        List<Double> hits = beats(NoteGenerator.generate(settings("pulse", "rhythm", "euclidean", "step", 0.25, "density", 0.3125), "clip", HARMONY, 0, 4, 0, 0));
        assertEquals(5, hits.size());
        for (int i = 1; i < hits.size(); i++) {
            double gap = hits.get(i) - hits.get(i - 1);
            assertTrue(gap == 0.75 || gap == 1.0, "gap " + gap);
        }
    }

    @Test
    void chordsPlayEveryNoteAndMoveSmoothly() {
        NoteGenerator.Settings chords = settings("chords", "step", 1.0, "low", 0, "high", 14, "start", 5);
        List<MusicSong.Note> notes = NoteGenerator.generate(chords, "clip", HARMONY, 0, 32, 0, 0);
        assertEquals(12, notes.size());
        List<Integer> previous = null;
        for (int block = 0; block < 4; block++) {
            double beat = block * 8.0;
            List<Integer> pitches = new ArrayList<>();
            for (MusicSong.Note note : notes) {
                if (note.beat() == beat) {
                    pitches.add(note.pitch());
                }
            }
            pitches.sort(null);
            assertEquals(3, pitches.size());
            for (int pitch : pitches) {
                assertTrue(chordClasses(HARMONY.chordAt(beat), 3).contains(Math.floorMod(pitch, 12)));
            }
            if (previous != null) {
                int moved = 0;
                for (int i = 0; i < 3; i++) {
                    moved += Math.abs(pitches.get(i) - previous.get(i));
                }
                assertTrue(moved <= 12, "voices moved " + moved);
            }
            previous = pitches;
        }
    }

    @Test
    void anotherIdeaWritesAnotherTune() {
        List<Integer> first = pitches(NoteGenerator.generate(settings("melody", "idea", 0, "density", 0.6), "clip", HARMONY, 0, 16, 0, 0));
        List<Integer> second = pitches(NoteGenerator.generate(settings("melody", "idea", 1, "density", 0.6), "clip", HARMONY, 0, 16, 0, 0));
        assertFalse(first.equals(second));
        assertEquals(first, pitches(NoteGenerator.generate(settings("melody", "idea", 0, "density", 0.6), "clip", HARMONY, 0, 16, 0, 0)));
    }

    @Test
    void ruleKindsReadBackAndHold() {
        for (StateRule.Kind kind : StateRule.Kind.values()) {
            StateRule rule = new StateRule("danger", kind, 0.25, 0.75);
            StateRule read = StateRule.read(rule.above(), rule.below(), rule.outside());
            assertEquals(kind, read.kind());
            boolean middle = StateRule.holds(rule.above(), rule.below(), rule.outside(), name -> 0.5);
            boolean top = StateRule.holds(rule.above(), rule.below(), rule.outside(), name -> 0.9);
            assertEquals(kind == StateRule.Kind.ABOVE || kind == StateRule.Kind.BETWEEN || kind == StateRule.Kind.BELOW, middle);
            assertEquals(kind == StateRule.Kind.ABOVE || kind == StateRule.Kind.OUTSIDE, top);
        }
    }

    @Test
    void shorteningALoopKeepsTheTimelineLength() {
        SongDocument document = new SongDocument(SongDocument.starter("x"));
        document.setClipLength("clip_1", 4);
        assertEquals(4, document.clip("clip_1").length());
        assertEquals(16, document.song().placements().getFirst().span(4));
        document.resizePlacement(0, 10, false);
        assertEquals(4, document.clip("clip_1").length());
        assertEquals(10, document.song().placements().getFirst().span(4));
        document.resizePlacement(0, 8, true);
        assertEquals(8, document.clip("clip_1").length());
        new SongComposition(document.song());
    }

    private static List<Double> beats(List<MusicSong.Note> notes) {
        List<Double> beats = new ArrayList<>();
        for (MusicSong.Note note : notes) {
            beats.add(note.beat());
        }
        return beats;
    }

    private static List<Integer> pitches(List<MusicSong.Note> notes) {
        List<Integer> pitches = new ArrayList<>();
        for (MusicSong.Note note : notes) {
            pitches.add(note.pitch());
        }
        return pitches;
    }
}
