package xyz.volcanobay.empiric.core.sound;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TimedInputTest {

    private static final SoundDefinition LEVEL = SoundDefinition.builder()
            .input("frequency", 0, 1, 0.1, "Hz", 0)
            .node("o", "empiric:add", n -> n.set("a", "$frequency").set("b", 0))
            .output("o").build(SoundNodeRegistry.withBuiltins());

    @Test
    void anInputChangesOnTheExactSampleItWasTimedFor() {
        ManagedVoice voice = new ManagedVoice(LEVEL, 1);
        voice.schedule(1000, 1000);
        voice.setInputAt(0, 0.3f, 1000 + 700);
        float[] first = new float[SoundFormat.BLOCK_SIZE];
        float[] second = new float[SoundFormat.BLOCK_SIZE];
        voice.renderBlock(first);
        voice.renderBlock(second);
        assertEquals(0.1, first[SoundFormat.BLOCK_SIZE - 1], 1e-6);
        int change = 700 - SoundFormat.BLOCK_SIZE;
        assertEquals(0.1, second[change - 1], 1e-6);
        assertEquals(0.3, second[change], 1e-6);
    }

    @Test
    void aVoiceHoldsUntilItsLength() {
        ManagedVoice voice = new ManagedVoice(LEVEL, 1);
        voice.schedule(1000, 1000);
        voice.setLength(500);
        assertTrue(voice.holdsAt(1499));
        assertFalse(voice.holdsAt(1500));
    }
}
