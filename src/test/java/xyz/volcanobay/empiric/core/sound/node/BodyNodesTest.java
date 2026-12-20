package xyz.volcanobay.empiric.core.sound.node;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.data.tree.DataNode;
import xyz.volcanobay.empiric.core.data.value.DataObject;
import xyz.volcanobay.empiric.core.sound.SoundDefinition;
import xyz.volcanobay.empiric.core.sound.SoundEngine;
import xyz.volcanobay.empiric.core.sound.SoundNodeRegistry;
import xyz.volcanobay.empiric.core.sound.SoundVoice;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BodyNodesTest {

    private static final int SECOND = 48000;

    private static DataObject params(double room) {
        DataNode node = DataNode.object();
        node.put("count", DataNode.of(200));
        node.put("length", DataNode.of(0.05));
        node.put("room", DataNode.of(room));
        node.put("seed", DataNode.of(3));
        return DataObject.of(node);
    }

    private static SoundDefinition body(double room) {
        return SoundDefinition.builder()
                .input("level", 0, 1, 0.2)
                .node("n", "empiric:white_noise", n -> n.set("amplitude", "$level"))
                .node("b", "empiric:body", n -> n.set("in", "n").set("count", 200).set("length", 0.05).set("room", room).set("seed", 3))
                .output("b").build(SoundNodeRegistry.withBuiltins());
    }

    private static SoundDefinition noise() {
        return SoundDefinition.builder()
                .input("level", 0, 1, 0.2)
                .node("n", "empiric:white_noise", n -> n.set("amplitude", "$level"))
                .output("n").build(SoundNodeRegistry.withBuiltins());
    }

    @Test
    void theBodyMatchesDirectConvolutionHoweverTheSamplesAreSplit() {
        float[] response = BodyNodes.response(params(0.4));
        float[] dry = render(noise());
        float[] wet = render(body(0.4));
        for (int n = 0; n < dry.length; n += 97) {
            double expected = 0;
            for (int k = 0; k < response.length && k <= n; k++) {
                expected += response[k] * dry[n - k];
            }
            assertEquals(expected, wet[n], 1e-3, "sample " + n);
        }
    }

    private static float[] render(SoundDefinition definition) {
        SoundEngine engine = new SoundEngine();
        SoundVoice voice = engine.play(definition, 5, 0);
        for (int i = 1; i < 40; i++) {
            engine.set(voice, "level", 0.2f, i * 211L);
        }
        return engine.renderOffline(SECOND / 4);
    }

    @Test
    void theBodyKeepsTheOverallLevel() {
        for (double room : new double[]{0, 0.6}) {
            float[] response = BodyNodes.response(params(room));
            double energy = 0;
            for (float value : response) {
                energy += value * value;
            }
            assertEquals(1, energy, 1e-3);
        }
    }

    @Test
    void theSameSeedBuildsTheSameBody() {
        assertArrayEquals(BodyNodes.response(params(0.3)), BodyNodes.response(params(0.3)));
        DataObject other = params(0.3);
        other.node().put("seed", DataNode.of(4));
        assertTrue(!Arrays.equals(BodyNodes.response(params(0.3)), BodyNodes.response(DataObject.of(other.node()))));
    }

    @Test
    void wanderStaysInRangeAndHoldsStillAtRateZero() {
        SoundEngine engine = new SoundEngine();
        engine.play(SoundDefinition.builder().node("w", "empiric:wander", n -> n.set("rate", 6).set("amount", 0.5))
                .output("w").build(SoundNodeRegistry.withBuiltins()), 9, 0);
        float[] moving = engine.renderOffline(SECOND * 2);
        float low = 1;
        float high = -1;
        for (float value : moving) {
            low = Math.min(low, value);
            high = Math.max(high, value);
        }
        assertTrue(low >= -0.5f && high <= 0.5f);
        assertTrue(high - low > 0.3f, "wander barely moved");

        SoundEngine still = new SoundEngine();
        still.play(SoundDefinition.builder().node("w", "empiric:wander", n -> n.set("rate", 0).set("amount", 1))
                .output("w").build(SoundNodeRegistry.withBuiltins()), 9, 0);
        float[] held = still.renderOffline(SECOND / 2);
        assertEquals(held[0], held[held.length - 1]);
    }
}
