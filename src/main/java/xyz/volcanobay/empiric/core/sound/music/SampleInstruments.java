package xyz.volcanobay.empiric.core.sound.music;

import xyz.volcanobay.empiric.core.data.tree.DataNode;
import xyz.volcanobay.empiric.core.sound.SoundDefinition;
import xyz.volcanobay.empiric.core.sound.SoundFormat;
import xyz.volcanobay.empiric.core.sound.SoundNodeRegistry;
import xyz.volcanobay.empiric.core.sound.SoundSamples;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Lets a recording from {@link SoundSamples} be played as an instrument. A track or drum pad whose sound is
 * {@code sample:<recording id>} plays that recording once per note, at its own speed on middle C and faster or slower
 * for higher or lower notes. Each note plays the whole recording however long the note is.
 */
public final class SampleInstruments {

    /** Marks a sound id as a recording rather than a sound definition. */
    public static final String PREFIX = "sample:";
    /** The pitch at which a recording plays at its own speed, middle C in Hz. */
    public static final double ROOT_FREQUENCY = 261.6256;

    private static final double FADE_IN = 0.002;
    private static final double FADE_OUT = 0.02;
    private static final double SLOWEST = 2;

    private SampleInstruments() {
    }

    private record Built(float[] recording, SoundDefinition definition) {
    }

    /** Whether a sound id names a recording. */
    public static boolean isSample(String sound) {
        return sound.startsWith(PREFIX);
    }

    /** The recording id inside a sample sound id. */
    public static String sampleId(String sound) {
        return sound.substring(PREFIX.length());
    }

    /** The sound id that plays a recording. */
    public static String soundId(String sampleId) {
        return PREFIX + sampleId;
    }

    /**
     * Builds an instrument that plays a recording. It sounds for the recording's length, or twice that so notes up to
     * an octave below middle C still finish.
     */
    public static SoundDefinition definition(String sampleId, float[] recording, SoundNodeRegistry nodes) {
        double hold = Math.max(0, recording.length / (double) SoundFormat.SAMPLE_RATE * SLOWEST - FADE_IN);
        DataNode points = DataNode.array(List.of(
                DataNode.array(List.of(DataNode.of(FADE_IN), DataNode.of(1.0))),
                DataNode.array(List.of(DataNode.of(hold), DataNode.of(1.0))),
                DataNode.array(List.of(DataNode.of(FADE_OUT), DataNode.of(0.0)))));
        return SoundDefinition.builder()
                .input("frequency", 20, 8000, ROOT_FREQUENCY)
                .input("velocity", 0, 1, 0.8)
                .node("speed", "empiric:multiply", node -> node.set("a", "$frequency").set("b", 1 / ROOT_FREQUENCY))
                .node("hold", "empiric:envelope", node -> node.set("points", points))
                .node("level", "empiric:multiply", node -> node.set("a", "hold").set("b", "$velocity"))
                .node("play", "empiric:sample", node -> node.set("sample", sampleId).set("speed", "speed").set("amplitude", "level"))
                .output("play")
                .build(nodes);
    }

    /**
     * Wraps a lookup of sound definitions so it also finds recordings. Instruments for recordings are built once and
     * rebuilt when the recording is reloaded.
     *
     * @param definitions finds ordinary sound definitions
     * @return a lookup that answers null for unknown ids and recordings that aren't loaded
     */
    public static Function<String, SoundDefinition> resolver(Function<String, SoundDefinition> definitions, SoundNodeRegistry nodes) {
        Map<String, Built> built = new ConcurrentHashMap<>();
        return sound -> {
            if (!isSample(sound)) {
                return definitions.apply(sound);
            }
            String id = sampleId(sound);
            float[] recording = SoundSamples.get(id);
            if (recording == null) {
                return null;
            }
            Built cached = built.get(id);
            if (cached == null || cached.recording() != recording) {
                cached = new Built(recording, definition(id, recording, nodes));
                built.put(id, cached);
            }
            return cached.definition();
        };
    }
}
