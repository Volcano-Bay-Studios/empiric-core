package xyz.volcanobay.empiric.core.sound;

import xyz.volcanobay.empiric.core.data.tree.DataNode;
import xyz.volcanobay.empiric.core.data.value.DataObject;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * A compiled sound that can be played any number of times. It is immutable and safe to share between threads.
 *
 * <p>Compiling throws a {@code DataException} if the graph is invalid, has a cycle, or is too expensive to run. Only
 * nodes that reach the output are kept.
 */
public final class SoundDefinition {

    private final SoundGraph graph;
    private final SoundInput[] inputs;
    final CompiledNode[] nodes;
    final int[] constantWires;
    final float[] constants;
    final int wireCount;
    final int outputWire;
    final int tailSamples;

    SoundDefinition(SoundGraph graph, SoundInput[] inputs, CompiledNode[] nodes, int[] constantWires, float[] constants, int wireCount, int outputWire, int tailSamples) {
        this.graph = graph;
        this.inputs = inputs;
        this.nodes = nodes;
        this.constantWires = constantWires;
        this.constants = constants;
        this.wireCount = wireCount;
        this.outputWire = outputWire;
        this.tailSamples = tailSamples;
    }

    public static SoundDefinition compile(SoundGraph graph, SoundNodeRegistry registry) {
        return compile(graph, registry, id -> null);
    }

    /** @param resolver finds embedded graphs by id, returning null for an unknown id */
    public static SoundDefinition compile(SoundGraph graph, SoundNodeRegistry registry, Function<String, SoundGraph> resolver) {
        return new SoundGraphCompiler(registry, resolver).compile(graph);
    }

    public static Builder builder() {
        return new Builder();
    }

    /** Whether the sound has an envelope, so that releasing it lets it ring out instead of cutting it off. */
    public boolean hasEnvelope() {
        for (CompiledNode node : nodes) {
            if (node.gated()) {
                return true;
            }
        }
        return false;
    }

    public SoundGraph graph() {
        return graph;
    }

    /** Whether music slurs overlapping notes on this sound into one. See {@link SoundGraph#legato}. */
    public boolean legato() {
        return graph.legato();
    }

    public int inputCount() {
        return inputs.length;
    }

    public SoundInput input(int index) {
        return inputs[index];
    }

    /** The index of the named input, or -1. */
    public int inputIndex(String name) {
        for (int i = 0; i < inputs.length; i++) {
            if (inputs[i].name().equals(name)) {
                return i;
            }
        }
        return -1;
    }

    public int nodeCount() {
        return nodes.length;
    }

    record CompiledNode(SoundNodeType type, DataObject params, String path, int[] inputs, int[] outputs, boolean gated) {
    }

    /** Builds the same {@link SoundGraph} that the equivalent JSON would load as. */
    public static final class Builder {

        private final DataNode inputs = DataNode.object();
        private final DataNode nodes = DataNode.object();
        private String output = "";
        private double tail;
        private String lod = "";
        private double lodDistance;
        private boolean legato;

        private Builder() {
        }

        public Builder input(String name, double min, double max, double defaultValue) {
            return input(name, min, max, defaultValue, "", 0.005);
        }

        /** @param smoothing seconds a change takes while the sound plays */
        public Builder input(String name, double min, double max, double defaultValue, String unit, double smoothing) {
            DataNode input = DataNode.object();
            input.put("min", DataNode.of(min));
            input.put("max", DataNode.of(max));
            input.put("default", DataNode.of(defaultValue));
            input.put("unit", DataNode.of(unit));
            input.put("smoothing", DataNode.of(smoothing));
            inputs.put(name, input);
            return this;
        }

        public Builder node(String name, String type) {
            return node(name, type, node -> {
            });
        }

        public Builder node(String name, String type, Consumer<NodeBuilder> setup) {
            NodeBuilder node = new NodeBuilder("type", type);
            setup.accept(node);
            nodes.put(name, node.node);
            return this;
        }

        /** Embeds another definition by id. Its inputs are set through {@code setup}. */
        public Builder graph(String name, String graphId, Consumer<NodeBuilder> setup) {
            NodeBuilder node = new NodeBuilder("graph", graphId);
            setup.accept(node);
            nodes.put(name, node.node);
            return this;
        }

        public Builder output(String reference) {
            this.output = reference;
            return this;
        }

        /** @param seconds how long the voice keeps playing after its envelopes finish */
        public Builder tail(double seconds) {
            this.tail = seconds;
            return this;
        }

        /**
         * Sets a cheaper definition to use far from the listener.
         *
         * @param id the cheaper definition
         * @param distance how many blocks away it takes over
         */
        public Builder lod(String id, double distance) {
            this.lod = id;
            this.lodDistance = distance;
            return this;
        }

        /** Makes music slur overlapping notes into one. See {@link SoundGraph#legato}. */
        public Builder legato(boolean legato) {
            this.legato = legato;
            return this;
        }

        public SoundGraph toGraph() {
            return new SoundGraph(DataObject.of(inputs.copy()), DataObject.of(nodes.copy()), output, tail, lod, lodDistance, legato);
        }

        public SoundDefinition build(SoundNodeRegistry registry) {
            return compile(toGraph(), registry);
        }

        public SoundDefinition build(SoundNodeRegistry registry, Function<String, SoundGraph> resolver) {
            return compile(toGraph(), registry, resolver);
        }
    }

    /** Sets a node's inputs and parameters. */
    public static final class NodeBuilder {

        private final DataNode node = DataNode.object();

        private NodeBuilder(String kind, String id) {
            node.put(kind, DataNode.of(id));
        }

        public NodeBuilder set(String key, double value) {
            node.put(key, DataNode.of(value));
            return this;
        }

        /** @param value a reference such as {@code "$force"} or {@code "osc.out"}, or a text parameter */
        public NodeBuilder set(String key, String value) {
            node.put(key, DataNode.of(value));
            return this;
        }

        public NodeBuilder set(String key, DataNode value) {
            node.put(key, value);
            return this;
        }
    }
}
