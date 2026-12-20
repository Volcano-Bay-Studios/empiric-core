package xyz.volcanobay.empiric.core.sound;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.data.TestJson;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SoundBusTest {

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

    private static SoundBusSettings compressed() {
        return new SoundBusSettings(-20, 4, 0.001, 0.05, 0, 1.5, 0, 0.1, 0.4);
    }

    private static SoundDefinition tone() {
        return SoundDefinition.builder().node("o", "empiric:sine", n -> n.set("frequency", 440)).output("o").build(SoundNodeRegistry.withBuiltins());
    }

    private static float settledPeak(SoundBusSettings settings, int bus, int voiceBus) {
        PeakOutput output = new PeakOutput();
        SoundVoiceManager manager = new SoundVoiceManager(output, 2, () -> 0);
        manager.setBus(bus, settings);
        ManagedVoice voice = new ManagedVoice(tone(), 1);
        voice.setBus(voiceBus);
        manager.play(voice);
        for (int i = 0; i < 100; i++) {
            manager.renderBlock();
        }
        return output.peak;
    }

    @Test
    void compressionTurnsALoudBusDown() {
        float open = settledPeak(SoundBusSettings.DEFAULT, 1, 1);
        float reduced = settledPeak(compressed(), 1, 1);
        assertEquals(1, open, 0.02f);
        double inputDb = 20 * Math.log10(open / Math.sqrt(2));
        double expectedDb = -20 + (inputDb + 20) / 4;
        double actualDb = 20 * Math.log10(reduced / Math.sqrt(2));
        assertEquals(expectedDb, actualDb, 1.5);
    }

    @Test
    void anotherBusIsLeftAlone() {
        assertEquals(1, settledPeak(compressed(), 2, 1), 0.02f);
    }

    @Test
    void compressionLetsGoInSilence() {
        SoundBusCompressor compressor = new SoundBusCompressor();
        compressor.configure(compressed());
        for (int i = 0; i < 100; i++) {
            compressor.update(1);
        }
        assertTrue(compressor.reductionDb() > 10);
        float gain = 0;
        for (int i = 0; i < 500; i++) {
            gain = compressor.update(0);
        }
        assertEquals(1, gain, 0.01f);
    }

    @Test
    void settingsLoadFromJson() {
        SoundBusSettings parsed = TestJson.read(TestJson.specs(), SoundBusSettings.class, "{\"reverb\": 0.4, \"reverb_decay\": 3, \"threshold\": -12}");
        assertEquals(0.4, parsed.reverb(), 1e-9);
        assertEquals(3, parsed.reverbDecay(), 1e-9);
        assertEquals(-12, parsed.threshold(), 1e-9);
    }
}
