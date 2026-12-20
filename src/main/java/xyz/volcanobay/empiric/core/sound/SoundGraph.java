package xyz.volcanobay.empiric.core.sound;

import xyz.volcanobay.empiric.core.data.Data;
import xyz.volcanobay.empiric.core.data.value.DataObject;

/**
 * The saved form of a sound definition, as written in JSON.
 *
 * <p>Each node has a {@code type}, or a {@code graph} id to embed another definition. Its other keys are inputs and
 * parameters. An input is a number, {@code "$name"} for a definition input, {@code "node"} for a node's first output,
 * or {@code "node.port"} for a named output. {@code "$gate"} is 1 until the voice is stopped.
 *
 * @param inputs input name to {@code min}, {@code max}, {@code default}, {@code unit} and {@code smoothing}
 * @param nodes node name to node
 * @param output the node that is heard, as {@code "node"} or {@code "node.port"}
 * @param tail seconds the voice keeps playing after its envelopes finish, for echoes and reverb
 * @param lod the id of a cheaper definition to use far from the listener, or empty for none. Inputs with the same name
 *            are passed on to it.
 * @param lodDistance how many blocks from the listener the cheaper definition takes over
 * @param legato whether music slurs overlapping notes into one, as a string player does without a new bow stroke.
 *               The playing note glides to the new pitch and velocity instead of a new note starting.
 */
public record SoundGraph(DataObject inputs, DataObject nodes, String output, double tail, String lod, @Data(id = "lod_distance") double lodDistance,
                         boolean legato) {

    public static final SoundGraph DEFAULT = new SoundGraph(DataObject.EMPTY, DataObject.EMPTY, "", 0, "", 0, false);

    /** A graph that starts a new note for every note. */
    public SoundGraph(DataObject inputs, DataObject nodes, String output, double tail, String lod, double lodDistance) {
        this(inputs, nodes, output, tail, lod, lodDistance, false);
    }

    /** A graph with no cheaper variant. */
    public SoundGraph(DataObject inputs, DataObject nodes, String output, double tail) {
        this(inputs, nodes, output, tail, "", 0, false);
    }
}
