package xyz.volcanobay.empiric.core.sound;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SoundPauseTest {

    private static final class PeakOutput implements SoundOutput {

        private float peak;
        private float firstSample;

        @Override
        public boolean acquire(ManagedVoice voice) {
            return true;
        }

        @Override
        public void submit(ManagedVoice voice, float[] samples, int count) {
            peak = 0;
            firstSample = samples[0];
            for (int i = 0; i < count; i++) {
                peak = Math.max(peak, Math.abs(samples[i]));
            }
        }

        @Override
        public void release(ManagedVoice voice) {
        }
    }

    @Test
    void pausedVoiceIsSilentAndResumesWhereItStopped() {
        SoundDefinition tone = SoundDefinition.builder().node("o", "empiric:sine", n -> n.set("frequency", 440)).output("o").build(SoundNodeRegistry.withBuiltins());
        PeakOutput output = new PeakOutput();
        SoundVoiceManager manager = new SoundVoiceManager(output, 2, () -> 0);
        ManagedVoice voice = new ManagedVoice(tone, 1);
        manager.play(voice);
        for (int i = 0; i < 4; i++) {
            manager.renderBlock();
        }
        assertTrue(output.peak > 0.5f);
        voice.setPaused(true);
        manager.renderBlock();
        for (int i = 0; i < 20; i++) {
            manager.renderBlock();
            assertEquals(0, output.peak);
        }
        assertEquals(1, manager.voiceCount());
        voice.setPaused(false);
        manager.renderBlock();
        assertEquals(0, output.firstSample, 0.01f);
        manager.renderBlock();
        assertTrue(output.peak > 0.5f);
    }
}
