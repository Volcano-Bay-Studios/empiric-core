package xyz.volcanobay.empiric.core.sound.fx;

import xyz.volcanobay.empiric.core.data.tree.DataNode;
import xyz.volcanobay.empiric.core.data.value.DataObject;
import xyz.volcanobay.empiric.core.sound.music.MusicSong;

import java.util.List;
import java.util.Map;

/** Ready-made effect chains to start from. */
public final class EffectPresets {

    /**
     * A named chain of effects.
     *
     * @param name the name shown in the editor
     * @param effects the effects it adds, in order
     */
    public record Preset(String name, List<MusicSong.Effect> effects) {
    }

    private static final List<Preset> ALL = List.of(
            new Preset("Small room", List.of(effect("empiric:reverb", Map.of("size", 0.3, "damping", 0.5, "mix", 0.18)))),
            new Preset("Big hall", List.of(effect("empiric:reverb", Map.of("size", 0.9, "damping", 0.3, "mix", 0.35)))),
            new Preset("Slapback", List.of(effect("empiric:delay", Map.of("time", 0.11, "feedback", 0.05, "spread", 0.0, "mix", 0.3)))),
            new Preset("Wide echo", List.of(effect("empiric:delay", Map.of("time", 0.45, "feedback", 0.45, "spread", 0.6, "mix", 0.28)))),
            new Preset("Warm", List.of(effect("empiric:eq", Map.of("g1", 3.0, "g5", -4.0)),
                    effect("empiric:compressor", Map.of("threshold", -18.0, "ratio", 2.5, "makeup", 2.0)))),
            new Preset("Bright", List.of(effect("empiric:eq", Map.of("g1", -3.0, "g4", 2.0, "g5", 4.0)))),
            new Preset("Telephone", List.of(effect("empiric:filter", Map.of("mode", 2.0, "cutoff", 1400.0, "resonance", 1.2)),
                    effect("empiric:distortion", Map.of("drive", 6.0, "tone", 5000.0, "mix", 0.6)))),
            new Preset("Lo-fi", List.of(effect("empiric:bitcrusher", Map.of("bits", 8.0, "rate", 4.0, "mix", 0.7)),
                    effect("empiric:filter", Map.of("mode", 0.0, "cutoff", 5000.0, "resonance", 0.7)))),
            new Preset("Punchy drums", List.of(effect("empiric:compressor", Map.of("threshold", -20.0, "ratio", 5.0, "attack", 12.0, "release", 90.0, "makeup", 4.0)),
                    effect("empiric:eq", Map.of("g1", 3.0)))),
            new Preset("Wide chorus", List.of(effect("empiric:chorus", Map.of("rate", 0.7, "depth", 0.6, "mix", 0.45)))),
            new Preset("Swirl", List.of(effect("empiric:phaser", Map.of("rate", 0.35, "depth", 0.8, "feedback", 0.45, "mix", 0.5)))),
            new Preset("Pumping", List.of(effect("empiric:duck", Map.of("amount", 0.8, "threshold", -24.0, "attack", 3.0, "release", 180.0)))));

    private EffectPresets() {
    }

    private static MusicSong.Effect effect(String type, Map<String, Double> values) {
        DataNode params = DataNode.object();
        for (Map.Entry<String, Double> value : values.entrySet()) {
            params.put(value.getKey(), DataNode.of(value.getValue().doubleValue()));
        }
        return new MusicSong.Effect(type, true, DataObject.of(params));
    }

    /** Every preset, in menu order. */
    public static List<Preset> all() {
        return ALL;
    }
}
