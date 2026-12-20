package xyz.volcanobay.empiric.core.sound.music;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.sound.SoundDefinition;
import xyz.volcanobay.empiric.core.sound.SoundEngine;
import xyz.volcanobay.empiric.core.sound.SoundNodeRegistry;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LegatoTest {

    private static final SoundNodeRegistry REGISTRY = SoundNodeRegistry.withBuiltins();
    private static final int BEAT = 24000;

    private static SoundDefinition tone(boolean legato) {
        return SoundDefinition.builder()
                .input("frequency", 20, 20000, 440, "Hz", 0)
                .input("velocity", 0, 1, 1)
                .node("e", "empiric:adsr", n -> n.set("attack", 0.001).set("decay", 0).set("sustain", 1).set("release", 0.002))
                .node("a", "empiric:multiply", n -> n.set("a", "e").set("b", "$velocity"))
                .node("o", "empiric:sine", n -> n.set("frequency", "$frequency").set("amplitude", "a"))
                .output("o").legato(legato).build(REGISTRY);
    }

    private static final class Slurs implements MusicBackend<Integer> {

        private final List<Long> starts = new ArrayList<>();
        private final List<long[]> slurs = new ArrayList<>();
        private final List<Float> slurFrequencies = new ArrayList<>();
        private boolean refuse;
        private long position;

        @Override
        public long position() {
            return position;
        }

        @Override
        public Integer start(SoundDefinition definition, long seed, float frequency, float velocity, long sample, long length) {
            starts.add(sample);
            return starts.size();
        }

        @Override
        public boolean slur(Integer voice, float frequency, float velocity, long sample, long end) {
            if (refuse) {
                return false;
            }
            slurs.add(new long[]{voice, sample, end});
            slurFrequencies.add(frequency);
            return true;
        }

        @Override
        public void release(Integer voice, long sample) {
        }
    }

    private static void play(Slurs backend, boolean legato, MusicComposition composition) {
        SoundDefinition sound = tone(legato);
        MusicSequencer<Integer> sequencer = new MusicSequencer<>(backend, new MusicClock(120, 0), composition, id -> sound, 5, 4, BEAT * 8, 4800);
        sequencer.pump();
    }

    private static MusicComposition firstBar(MusicComposition notes) {
        return bar -> {
            if (bar.index() == 0) {
                notes.compose(bar);
            }
        };
    }

    @Test
    void anOverlappingNoteCarriesTheHeldNoteOn() {
        Slurs backend = new Slurs();
        play(backend, true, firstBar(bar -> {
            bar.note("t", 0, 1.5, 60, 1);
            bar.note("t", 1, 1, 62, 1);
            bar.note("t", 2, 1, 64, 1);
        }));
        assertEquals(List.of(0L, 2L * BEAT), backend.starts);
        assertEquals(1, backend.slurs.size());
        assertEquals(1, backend.slurs.get(0)[0]);
        assertEquals(BEAT, backend.slurs.get(0)[1]);
        assertEquals(2L * BEAT, backend.slurs.get(0)[2]);
        assertEquals(Pitch.frequency(62), backend.slurFrequencies.get(0), 1e-3);
    }

    @Test
    void chordsAndOrdinarySoundsStillStartEveryNote() {
        Slurs chord = new Slurs();
        play(chord, true, firstBar(bar -> {
            bar.note("t", 0, 2, 60, 1);
            bar.note("t", 0, 2, 64, 1);
        }));
        assertEquals(2, chord.starts.size());
        assertTrue(chord.slurs.isEmpty());

        Slurs plain = new Slurs();
        play(plain, false, firstBar(bar -> {
            bar.note("t", 0, 1.5, 60, 1);
            bar.note("t", 1, 1, 62, 1);
        }));
        assertEquals(2, plain.starts.size());
        assertTrue(plain.slurs.isEmpty());
    }

    @Test
    void aBackendThatCantSlurStartsTheNoteInstead() {
        Slurs backend = new Slurs();
        backend.refuse = true;
        play(backend, true, firstBar(bar -> {
            bar.note("t", 0, 1.5, 60, 1);
            bar.note("t", 1, 1, 62, 1);
        }));
        assertEquals(List.of(0L, (long) BEAT), backend.starts);
    }

    @Test
    void aSlurredNoteChangesPitchWithoutAGap() {
        SoundEngine engine = new SoundEngine();
        EngineMusicBackend backend = new EngineMusicBackend(engine);
        SoundDefinition sound = tone(true);
        MusicSequencer<xyz.volcanobay.empiric.core.sound.SoundVoice> sequencer = new MusicSequencer<>(backend, new MusicClock(120, 0),
                bar -> {
                    if (bar.index() == 0) {
                        bar.note("t", 0, 1.5, 69, 1);
                        bar.note("t", 1, 1, 81, 1);
                    }
                }, id -> sound, 5, 4, BEAT * 8, 4800);
        sequencer.pump();
        float[] out = engine.renderOffline(BEAT * 3);
        assertEquals(440, crossings(out, BEAT / 2, BEAT - 100), 4);
        assertEquals(880, crossings(out, BEAT + 100, BEAT * 3 / 2), 4);
        float quietest = 1;
        for (int i = BEAT - 2400; i < BEAT + 2400; i += 24) {
            float peak = 0;
            for (int j = i; j < i + 120; j++) {
                peak = Math.max(peak, Math.abs(out[j]));
            }
            quietest = Math.min(quietest, peak);
        }
        assertTrue(quietest > 0.8f, "the note dipped to " + quietest + " where it should have slurred");
        float after = 0;
        for (int i = BEAT * 2 + 2400; i < BEAT * 3; i++) {
            after = Math.max(after, Math.abs(out[i]));
        }
        assertTrue(after < 1e-3, "the slurred note didn't release at the end of the second note");
    }

    private static double crossings(float[] samples, int from, int to) {
        int count = 0;
        for (int i = from + 1; i < to; i++) {
            if (samples[i - 1] <= 0 && samples[i] > 0) {
                count++;
            }
        }
        return count * 48000.0 / (to - from);
    }
}
