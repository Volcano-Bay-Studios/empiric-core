package xyz.volcanobay.empiric.core.sound.music;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.data.value.DataObject;
import xyz.volcanobay.empiric.core.sound.SoundDefinition;
import xyz.volcanobay.empiric.core.sound.SoundFormat;
import xyz.volcanobay.empiric.core.sound.SoundSamples;
import xyz.volcanobay.empiric.core.sound.fx.MixGraph;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AudioClipTest {

    private static final int BEAT = SoundFormat.SAMPLE_RATE / 2;
    private static final MusicSong.Track TRACK = new MusicSong.Track("t", "T", "", 1, 16, false);

    private static final class Cues implements MusicBackend<Integer> {

        private final List<AudioCue> started = new ArrayList<>();
        private final List<Long> stops = new ArrayList<>();

        @Override
        public long position() {
            return 0;
        }

        @Override
        public Integer start(SoundDefinition definition, long seed, float frequency, float velocity, long sample, long length) {
            return 0;
        }

        @Override
        public void release(Integer voice, long sample) {
        }

        @Override
        public void startAudio(AudioCue cue) {
            started.add(cue);
        }

        @Override
        public void stopAudio(Object owner, long sample) {
            stops.add(sample);
        }
    }

    @AfterEach
    void forgetRecordings() {
        SoundSamples.replace(Map.of());
    }

    private static void loadSecond() {
        float[] left = new float[SoundFormat.SAMPLE_RATE];
        float[] right = new float[SoundFormat.SAMPLE_RATE];
        Arrays.fill(left, 0.1f);
        Arrays.fill(right, 0.05f);
        SoundSamples.replace(Map.of(), Map.of("test:second", new float[][]{left, right}));
    }

    private static MusicSong song(MusicSong.Placement placement) {
        MusicSong.Clip clip = MusicSong.Clip.ofAudio("a", "A", "test:second", 2);
        return new MusicSong(120, 4, "A3", "minor", List.of(0), 1, false, DataObject.EMPTY, List.of(TRACK), List.of(clip), List.of(placement), List.of());
    }

    private static MusicSong.Placement placed(double beat, double length, double offset, double fadeIn, double fadeOut) {
        return new MusicSong.Placement("t", "a", beat, 1, length, DataObject.EMPTY, DataObject.EMPTY, DataObject.EMPTY, offset, 0.5, fadeIn, fadeOut);
    }

    private static Cues play(MusicSong song, double from, int bars) {
        Cues cues = new Cues();
        int startBar = (int) Math.floor(from / song.beatsPerBar());
        SongComposition composition = new SongComposition(song, startBar);
        composition.skipBefore(from);
        MusicSequencer<Integer> sequencer = new MusicSequencer<>(cues, new MusicClock(song.bpm(), 0), composition, id -> null, 1, song.beatsPerBar(),
                (long) BEAT * 4 * bars - 1, Long.MAX_VALUE / 2);
        sequencer.pump();
        return cues;
    }

    @Test
    void anAudioClipPlaysWhereItIsPlacedForTheRecordingsLength() {
        loadSecond();
        Cues cues = play(song(placed(4, 0, 0, 0, 0)), 0, 3);
        assertEquals(1, cues.started.size());
        AudioCue cue = cues.started.getFirst();
        assertEquals("t", cue.channel());
        assertEquals(4L * BEAT, cue.origin());
        assertEquals(4L * BEAT, cue.start());
        assertEquals(6L * BEAT, cue.end());
        assertEquals(0.5f, cue.gain());
        assertSame(SoundSamples.stereo("test:second")[1], cue.right());
    }

    @Test
    void startingPartwayThroughPlaysFromTheMatchingPointInTheRecording() {
        loadSecond();
        Cues cues = play(song(placed(4, 0, 0, 0, 0)), 5, 3);
        assertEquals(1, cues.started.size());
        AudioCue cue = cues.started.getFirst();
        assertEquals(0, cue.origin());
        assertEquals(BEAT, cue.start());
        assertEquals(2L * BEAT, cue.end());
    }

    @Test
    void aTrimmedLoopingPlacementPlaysEachPassWithFadesAtItsEdges() {
        loadSecond();
        Cues cues = play(song(placed(4, 4, 1, 1, 1)), 0, 3);
        assertEquals(3, cues.started.size());
        long[][] expected = {{3, 4, 5}, {5, 5, 7}, {7, 7, 8}};
        for (int i = 0; i < 3; i++) {
            AudioCue cue = cues.started.get(i);
            assertEquals(expected[i][0] * BEAT, cue.origin());
            assertEquals(expected[i][1] * BEAT, cue.start());
            assertEquals(expected[i][2] * BEAT, cue.end());
            assertEquals(4L * BEAT, cue.fadeInFrom());
            assertEquals(5L * BEAT, cue.fadeInTo());
            assertEquals(7L * BEAT, cue.fadeOutFrom());
            assertEquals(8L * BEAT, cue.fadeOutTo());
        }
        AudioCue middle = cues.started.get(1);
        assertEquals(0.25f, cues.started.getFirst().gainAt(4L * BEAT + BEAT / 2), 1e-3);
        assertEquals(0.5f, middle.gainAt(6L * BEAT), 1e-3);
    }

    @Test
    void stoppingTheSequencerStopsItsAudio() {
        loadSecond();
        Cues cues = new Cues();
        MusicSequencer<Integer> sequencer = new MusicSequencer<>(cues, new MusicClock(120, 0), new SongComposition(song(placed(4, 0, 0, 0, 0))), id -> null, 1, 4,
                BEAT, Long.MAX_VALUE / 2);
        sequencer.pump();
        sequencer.stop();
        assertEquals(List.of(0L), cues.stops);
        assertTrue(cues.started.isEmpty());
    }

    @Test
    void theMixerPlaysACueInStereoUntilItIsStopped() {
        loadSecond();
        MusicSong song = song(placed(0, 0, 0, 0, 0));
        MixGraph graph = new MixGraph();
        graph.configure(song);
        float[][] recording = SoundSamples.stereo("test:second");
        Object owner = new Object();
        graph.play(new AudioCue(owner, "t", recording[0], recording[1], 1, 0, 0, SoundFormat.SAMPLE_RATE, 0, 0, SoundFormat.SAMPLE_RATE, SoundFormat.SAMPLE_RATE));
        float[] left = new float[SoundFormat.BLOCK_SIZE];
        float[] right = new float[SoundFormat.BLOCK_SIZE];
        long position = 0;
        for (int block = 0; block < 4; block++) {
            graph.playAudio(position);
            graph.render(left, right);
            position += SoundFormat.BLOCK_SIZE;
        }
        assertEquals(0.1f, left[SoundFormat.BLOCK_SIZE - 1], 2e-3);
        assertEquals(0.05f, right[SoundFormat.BLOCK_SIZE - 1], 2e-3);
        graph.stopAudio(owner, position);
        for (int block = 0; block < 4; block++) {
            graph.playAudio(position);
            graph.render(left, right);
            position += SoundFormat.BLOCK_SIZE;
        }
        assertEquals(0, left[SoundFormat.BLOCK_SIZE - 1], 1e-6);
        assertEquals(0, right[SoundFormat.BLOCK_SIZE - 1], 1e-6);
    }

    @Test
    void changingTheTempoKeepsAudioClipsPlayingTheSameStretchOfTheRecording() {
        SongDocument document = new SongDocument(song(placed(4, 2, 1, 0.5, 0.5)));
        document.setSettings("", 60, 4, "A3", "minor", false);
        MusicSong changed = document.song();
        assertEquals(1, changed.clips().getFirst().length(), 1e-9);
        MusicSong.Placement placement = changed.placements().getFirst();
        assertEquals(4, placement.beat(), 1e-9);
        assertEquals(1, placement.length(), 1e-9);
        assertEquals(0.5, placement.offset(), 1e-9);
        assertEquals(0.25, placement.fadeIn(), 1e-9);
    }

    @Test
    void splittingKeepsTheFadeInOnTheFirstHalfAndTheFadeOutOnTheSecond() {
        SongDocument document = new SongDocument(song(placed(0, 2, 0, 0.5, 0.5)));
        document.splitPlacement(0, 1);
        MusicSong.Placement first = document.song().placements().get(0);
        MusicSong.Placement second = document.song().placements().get(1);
        assertEquals(0.5, first.fadeIn(), 1e-9);
        assertEquals(0, first.fadeOut(), 1e-9);
        assertEquals(0, second.fadeIn(), 1e-9);
        assertEquals(0.5, second.fadeOut(), 1e-9);
        assertEquals(0.5, second.volume(), 1e-9);
    }

    @Test
    void stereoAudioKeepsItsSides() {
        float[] interleaved = {0.5f, -0.5f, 0.25f, -0.25f};
        float[][] stereo = SoundSamples.convertStereo(interleaved, 2, SoundFormat.SAMPLE_RATE);
        assertEquals(0.25f, stereo[0][1]);
        assertEquals(-0.25f, stereo[1][1]);
        assertEquals(0, SoundSamples.mixDown(stereo)[0]);
    }
}
