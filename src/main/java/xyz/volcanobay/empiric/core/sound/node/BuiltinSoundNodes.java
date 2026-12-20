package xyz.volcanobay.empiric.core.sound.node;

import xyz.volcanobay.empiric.core.sound.SoundNodeRegistry;

/** Registers the built-in nodes under the {@code empiric} namespace. */
public final class BuiltinSoundNodes {

    private BuiltinSoundNodes() {
    }

    public static void register(SoundNodeRegistry registry) {
        OscillatorNodes.register(registry);
        NoiseNodes.register(registry);
        FilterNodes.register(registry);
        EnvelopeNodes.register(registry);
        DelayNodes.register(registry);
        MathNodes.register(registry);
        SampleNodes.register(registry);
        EffectNodes.register(registry);
        StringNodes.register(registry);
        BodyNodes.register(registry);
        BrassNodes.register(registry);
    }
}
