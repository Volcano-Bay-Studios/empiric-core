package xyz.volcanobay.empiric.core.sound.node;

import xyz.volcanobay.empiric.core.data.value.DataObject;
import xyz.volcanobay.empiric.core.sound.SoundNode;
import xyz.volcanobay.empiric.core.sound.SoundNodeRegistry;
import xyz.volcanobay.empiric.core.sound.SoundNodeType;
import xyz.volcanobay.empiric.core.sound.fx.AudioEffect;
import xyz.volcanobay.empiric.core.sound.fx.Effects;

import java.util.ArrayList;
import java.util.List;

/**
 * The track effects as sound graph nodes, so one sound can have its own effects. Settings are inputs that can be wired
 * and change while the sound plays, except for the EQ's many bands, which are fixed settings on the node.
 */
final class EffectNodes {

    private static final int CONTROL_SAMPLES = 64;
    private static final int REVERB_MEMORY = 30000;
    private static final int CHORUS_MEMORY = 9600;

    private EffectNodes() {
    }

    static void register(SoundNodeRegistry registry) {
        registerFixed(registry, "empiric:eq");
        registerWired(registry, "empiric:compressor", 0);
        registerWired(registry, "empiric:distortion", 0);
        registerWired(registry, "empiric:reverb", REVERB_MEMORY);
        registerWired(registry, "empiric:chorus", CHORUS_MEMORY);
        registerWired(registry, "empiric:phaser", 0);
        registerWired(registry, "empiric:bitcrusher", 0);
    }

    private static void registerFixed(SoundNodeRegistry registry, String id) {
        SoundNodeType type = SoundNodeType.of(id, (params, random) -> {
            AudioEffect effect = Effects.create(id);
            Effects.configure(effect, id, params);
            return new EffectNode(effect, new String[0]);
        }).input("in", 0);
        for (Effects.Param param : Effects.type(id).params()) {
            type.param(param.key(), param.fallback());
        }
        registry.register(type);
    }

    private static void registerWired(SoundNodeRegistry registry, String id, int memory) {
        List<String> keys = new ArrayList<>();
        for (Effects.Param param : Effects.type(id).params()) {
            keys.add(param.key());
        }
        String[] names = keys.toArray(new String[0]);
        SoundNodeType type = SoundNodeType.of(id, (DataObject params, xyz.volcanobay.empiric.core.sound.SoundRandom random) -> new EffectNode(Effects.create(id), names))
                .input("in", 0).memory(params -> memory);
        for (Effects.Param param : Effects.type(id).params()) {
            type.input(param.key(), (float) param.fallback());
        }
        registry.register(type);
    }

    private static final class EffectNode extends SoundNode {

        private final AudioEffect effect;
        private final String[] keys;
        private final float[] applied;
        private final float[] left = new float[CONTROL_SAMPLES];
        private final float[] right = new float[CONTROL_SAMPLES];
        private int position;

        private EffectNode(AudioEffect effect, String[] keys) {
            this.effect = effect;
            this.keys = keys;
            applied = new float[keys.length];
            java.util.Arrays.fill(applied, Float.NaN);
        }

        @Override
        public void process(float[][] in, float[][] out, int count) {
            int done = 0;
            while (done < count) {
                if (position == 0) {
                    for (int k = 0; k < keys.length; k++) {
                        float value = in[k + 1][done];
                        if (value != applied[k]) {
                            applied[k] = value;
                            effect.set(keys[k], value);
                        }
                    }
                }
                int size = Math.min(count - done, CONTROL_SAMPLES - position);
                System.arraycopy(in[0], done, left, 0, size);
                System.arraycopy(in[0], done, right, 0, size);
                effect.process(left, right, size);
                for (int i = 0; i < size; i++) {
                    out[0][done + i] = (left[i] + right[i]) * 0.5f;
                }
                done += size;
                position = (position + size) % CONTROL_SAMPLES;
            }
        }
    }
}
