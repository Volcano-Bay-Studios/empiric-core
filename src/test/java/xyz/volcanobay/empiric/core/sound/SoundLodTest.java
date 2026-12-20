package xyz.volcanobay.empiric.core.sound;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SoundLodTest {

    private static final class PeakOutput implements SoundOutput {

        private float peak;

        @Override
        public boolean acquire(ManagedVoice voice) {
            return true;
        }

        @Override
        public void submit(ManagedVoice voice, float[] samples, int count) {
            peak = 0;
            for (int i = 0; i < count; i++) {
                peak = Math.max(peak, Math.abs(samples[i]));
            }
        }

        @Override
        public void release(ManagedVoice voice) {
        }
    }

    private static SoundDefinition tone(double amplitude) {
        return SoundDefinition.builder().input("level", 0, 1, amplitude).node("o", "empiric:sine", n -> n.set("frequency", 440).set("amplitude", "$level")).output("o").build(SoundNodeRegistry.withBuiltins());
    }

    @Test
    void switchesToTheCheapVariantAndBackWhileTheClockRuns() {
        PeakOutput output = new PeakOutput();
        SoundVoiceManager manager = new SoundVoiceManager(output, 2, () -> 0);
        ManagedVoice voice = new ManagedVoice(tone(1), 1, tone(0));
        manager.play(voice);
        for (int i = 0; i < 4; i++) {
            manager.renderBlock();
        }
        assertTrue(output.peak > 0.5f);
        voice.setLowDetail(true);
        manager.renderBlock();
        manager.renderBlock();
        assertEquals(0, output.peak, 1e-4f);
        assertEquals(6L * SoundFormat.BLOCK_SIZE, voice.position());
        voice.setLowDetail(false);
        manager.renderBlock();
        manager.renderBlock();
        assertTrue(output.peak > 0.5f);
    }

    @Test
    void inputsReachTheCheapVariantByName() {
        PeakOutput output = new PeakOutput();
        SoundVoiceManager manager = new SoundVoiceManager(output, 2, () -> 0);
        ManagedVoice voice = new ManagedVoice(tone(1), 1, tone(1));
        voice.setLowDetail(true);
        manager.play(voice);
        manager.renderBlock();
        manager.renderBlock();
        assertTrue(output.peak > 0.5f);
        manager.set(voice, 0, 0);
        for (int i = 0; i < 8; i++) {
            manager.renderBlock();
        }
        assertEquals(0, output.peak, 1e-3f);
    }

    @Test
    void aGraphWithoutLodFieldsLoadsWithNone() {
        SoundGraph graph = SoundDefinition.builder().node("o", "empiric:sine").output("o").toGraph();
        assertEquals("", graph.lod());
        SoundGraph withLod = SoundDefinition.builder().node("o", "empiric:sine").output("o").lod("empiric:cheap", 24).toGraph();
        assertEquals("empiric:cheap", withLod.lod());
        assertEquals(24, withLod.lodDistance());
    }
}
