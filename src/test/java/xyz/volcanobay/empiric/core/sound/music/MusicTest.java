package xyz.volcanobay.empiric.core.sound.music;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.sound.ManagedVoice;
import xyz.volcanobay.empiric.core.sound.SoundDefinition;
import xyz.volcanobay.empiric.core.sound.SoundEngine;
import xyz.volcanobay.empiric.core.sound.SoundFormat;
import xyz.volcanobay.empiric.core.sound.SoundNodeRegistry;
import xyz.volcanobay.empiric.core.sound.SoundOutput;
import xyz.volcanobay.empiric.core.sound.SoundVoice;
import xyz.volcanobay.empiric.core.sound.SoundVoiceManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MusicTest {

    private static final SoundNodeRegistry REGISTRY = SoundNodeRegistry.withBuiltins();
    private static final SoundDefinition TONE = SoundDefinition.builder()
            .input("frequency", 20, 8000, 440)
            .input("velocity", 0, 1, 1)
            .node("e", "empiric:adsr", n -> n.set("attack", 0.001).set("decay", 0.01).set("sustain", 1).set("release", 0.01))
            .node("a", "empiric:multiply", n -> n.set("a", "e").set("b", "$velocity"))
            .node("o", "empiric:sine", n -> n.set("frequency", "$frequency").set("amplitude", "a"))
            .output("o").build(REGISTRY);
    private static final SoundDefinition CONSTANT = SoundDefinition.builder()
            .node("c", "empiric:add", n -> n.set("a", 1).set("b", 0)).output("c").build(REGISTRY);

    private static final class Recorder implements MusicBackend<Integer> {

        private final List<Long> starts = new ArrayList<>();
        private final List<Double> frequencies = new ArrayList<>();
        private final List<Long> releases = new ArrayList<>();
        private long position;

        @Override
        public long position() {
            return position;
        }

        @Override
        public Integer start(SoundDefinition definition, long seed, float frequency, float velocity, long sample, long length) {
            starts.add(sample);
            frequencies.add((double) frequency);
            return starts.size();
        }

        @Override
        public void release(Integer voice, long sample) {
            releases.add(sample);
        }
    }

    private static final class Capture implements SoundOutput {

        private final float[] samples = new float[SoundFormat.BLOCK_SIZE * 16];
        private int block;

        @Override
        public boolean acquire(ManagedVoice voice) {
            return true;
        }

        @Override
        public void submit(ManagedVoice voice, float[] block, int count) {
            System.arraycopy(block, 0, samples, this.block * SoundFormat.BLOCK_SIZE, count);
        }

        @Override
        public void release(ManagedVoice voice) {
        }
    }

    private static MusicSequencer<Integer> sequencer(Recorder recorder, MusicComposition composition) {
        return new MusicSequencer<>(recorder, new MusicClock(120, 0), composition, id -> TONE, 5, 4, 12000, 4800);
    }

    @Test
    void pitchHelpersAgree() {
        assertEquals(440, Pitch.frequency(69), 1e-9);
        assertEquals(60, Pitch.parse("C4"));
        assertEquals(61, Pitch.parse("Db4"));
        assertEquals(66, Pitch.parse("F#4"));
        assertEquals(21, Pitch.parse("A0"));
        assertEquals("A#3", Pitch.name(58));
        assertEquals(57, Pitch.note(Pitch.frequency(57)), 1e-9);
        assertThrows(IllegalArgumentException.class, () -> Pitch.parse("H2"));
    }

    @Test
    void scalesWrapAcrossOctaves() {
        assertEquals(72, Scale.MAJOR.note(60, 7));
        assertEquals(59, Scale.MAJOR.note(60, -1));
        assertEquals(List.of(57, 60, 64), Scale.MINOR.chord(57, 0, 3));
        assertEquals(64, Scale.MAJOR.snap(60, 64));
        assertEquals(62, Scale.MAJOR.snap(60, 63));
    }

    @Test
    void clockFollowsTempoChangesWithoutDrift() {
        MusicClock clock = new MusicClock(120, 1000);
        assertEquals(1000 + 24000, clock.sampleAt(1));
        assertEquals(1000 + 24000L * 100000, clock.sampleAt(100000));
        clock.setTempo(4, 60);
        assertEquals(1000 + 4 * 24000 + 48000, clock.sampleAt(5));
        assertEquals(120, clock.tempoAt(3.5));
        assertEquals(60, clock.tempoAt(4));
    }

    @Test
    void notesStartOnExactSamplesHoweverPumpIsCalled() {
        Recorder recorder = new Recorder();
        MusicSequencer<Integer> sequencer = sequencer(recorder, bar -> bar.note("t", 0.5, 0.25, 69, 1));
        for (long at = 0; at < 24000 * 9; at += 777) {
            recorder.position = at;
            sequencer.pump();
        }
        assertEquals(List.of(12000L, 12000L + 96000, 12000L + 192000), recorder.starts.subList(0, 3));
        assertEquals(440, recorder.frequencies.getFirst(), 1e-3);
    }

    @Test
    void anInstrumentPastItsLimitReleasesItsOldestNote() {
        Recorder recorder = new Recorder();
        MusicSequencer<Integer> sequencer = sequencer(recorder, bar -> {
            if (bar.index() == 0) {
                bar.note("t", 0, 4, 60, 1);
                bar.note("t", 1, 4, 62, 1);
            }
        });
        sequencer.polyphony("t", 1);
        sequencer.pump();
        recorder.position = 24000;
        sequencer.pump();
        assertEquals(List.of(24000L), recorder.releases);
    }

    @Test
    void compositionsReactToState() {
        Recorder recorder = new Recorder();
        MusicSequencer<Integer> sequencer = sequencer(recorder, bar -> {
            if (bar.state("danger", 0) > 0.5f) {
                bar.note("t", 0, 1, 69, 1);
            }
        });
        recorder.position = 10;
        sequencer.pump();
        assertTrue(recorder.starts.isEmpty());
        sequencer.setState("danger", 1);
        recorder.position = 96000;
        sequencer.pump();
        assertEquals(List.of(96000L), recorder.starts);
    }

    @Test
    void lateNotesAreDroppedNotPlayedOutOfTime() {
        Recorder recorder = new Recorder();
        MusicSequencer<Integer> sequencer = sequencer(recorder, bar -> bar.note("t", 0, 1, 69, 1));
        recorder.position = 90000;
        sequencer.pump();
        assertFalse(recorder.starts.contains(0L));
        assertEquals(1, sequencer.droppedNotes());
    }

    private static float[] renderPiece(long seed) {
        SoundEngine engine = new SoundEngine();
        MusicSequencer<SoundVoice> sequencer = new MusicSequencer<>(new EngineMusicBackend(engine), new MusicClock(140, 0), bar -> {
            for (int beat = 0; beat < bar.beats(); beat++) {
                int degree = (int) (bar.random().nextFloat() * 8);
                bar.note("t", beat, 0.4, Scale.MINOR_PENTATONIC.note(57, degree), 0.7f);
            }
        }, Map.of("t", TONE)::get, seed, 4, 9600, 4800);
        float[] out = new float[96000];
        for (int at = 0; at < out.length; at += 1000) {
            sequencer.pump();
            engine.render(out, at, Math.min(1000, out.length - at));
        }
        return out;
    }

    @Test
    void aPieceRendersIdenticallyFromTheSameSeed() {
        float[] first = renderPiece(3);
        assertArrayEquals(first, renderPiece(3));
        assertFalse(java.util.Arrays.equals(first, renderPiece(4)));
    }

    @Test
    void managerStartsVoicesPartWayThroughABlock() {
        Capture capture = new Capture();
        SoundVoiceManager manager = new SoundVoiceManager(capture, 4, () -> 0);
        ManagedVoice voice = new ManagedVoice(CONSTANT, 1);
        manager.playAt(voice, 1300);
        for (int i = 0; i < 6; i++) {
            capture.block = i;
            manager.renderBlock();
        }
        int first = -1;
        for (int i = 0; i < capture.samples.length && first < 0; i++) {
            if (capture.samples[i] != 0) {
                first = i;
            }
        }
        assertEquals(1300, first);
        assertEquals(1, capture.samples[1300], 1e-6f);
    }

    @Test
    void managerReleasesAndCancelsScheduledVoices() {
        Capture capture = new Capture();
        SoundVoiceManager manager = new SoundVoiceManager(capture, 4, () -> 0);
        ManagedVoice held = new ManagedVoice(CONSTANT, 1);
        held.setLength(1024);
        manager.play(held);
        ManagedVoice cancelled = new ManagedVoice(CONSTANT, 2);
        manager.playAt(cancelled, 5000);
        manager.renderBlock();
        manager.releaseAt(cancelled, 0);
        for (int i = 0; i < 12; i++) {
            manager.renderBlock();
        }
        assertTrue(held.isFinished());
        assertTrue(cancelled.isFinished());
        assertEquals(0, manager.voiceCount());
    }
}
