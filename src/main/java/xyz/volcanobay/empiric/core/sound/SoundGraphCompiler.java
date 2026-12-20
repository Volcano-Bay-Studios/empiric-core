package xyz.volcanobay.empiric.core.sound;

import xyz.volcanobay.empiric.core.data.DataException;
import xyz.volcanobay.empiric.core.data.tree.DataNode;
import xyz.volcanobay.empiric.core.data.value.DataObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

final class SoundGraphCompiler {

    static final int MAX_NODES = 256;
    static final int MAX_DEPTH = 8;
    static final int MAX_MEMORY_SAMPLES = SoundFormat.SAMPLE_RATE * 10;
    private static final String GATE = "gate";

    private final SoundNodeRegistry registry;
    private final Function<String, SoundGraph> resolver;
    private final List<SoundDefinition.CompiledNode> compiled = new ArrayList<>();
    private final Map<Integer, Integer> constantWires = new HashMap<>();
    private final List<Float> constantValues = new ArrayList<>();
    private final List<Integer> constantIndices = new ArrayList<>();
    private int wireCount;
    private int memory;

    SoundGraphCompiler(SoundNodeRegistry registry, Function<String, SoundGraph> resolver) {
        this.registry = registry;
        this.resolver = resolver;
    }

    SoundDefinition compile(SoundGraph graph) {
        SoundInput[] inputs = readInputs(graph);
        Map<String, Integer> bindings = new HashMap<>();
        bindings.put(GATE, 0);
        for (int i = 0; i < inputs.length; i++) {
            bindings.put(inputs[i].name(), i + 1);
        }
        wireCount = inputs.length + 1;
        int output = flatten(graph, "", bindings, new ArrayList<>());
        float[] constants = new float[constantValues.size()];
        int[] constantWireIds = new int[constants.length];
        for (int i = 0; i < constants.length; i++) {
            constants[i] = constantValues.get(i);
            constantWireIds[i] = constantIndices.get(i);
        }
        int tailSamples = (int) Math.ceil(Math.max(0, graph.tail()) * SoundFormat.SAMPLE_RATE);
        return new SoundDefinition(graph, inputs, compiled.toArray(new SoundDefinition.CompiledNode[0]), constantWireIds, constants, wireCount, output, tailSamples);
    }

    private static SoundInput[] readInputs(SoundGraph graph) {
        if (graph.inputs() == null) {
            return new SoundInput[0];
        }
        List<SoundInput> inputs = new ArrayList<>();
        for (String name : graph.inputs().keys()) {
            if (name.equals(GATE)) {
                throw new DataException("\"gate\" is a reserved input name");
            }
            DataObject input = graph.inputs().getObject(name);
            float min = (float) input.getDouble("min", 0);
            float max = (float) input.getDouble("max", 1);
            if (!(min <= max)) {
                throw new DataException("Input " + name + " has min above max");
            }
            float fallback = Math.max(min, Math.min(max, (float) input.getDouble("default", min)));
            float smoothing = (float) Math.max(0, input.getDouble("smoothing", 0.005));
            inputs.add(new SoundInput(name, min, max, fallback, input.getString("unit", ""), smoothing));
        }
        return inputs.toArray(new SoundInput[0]);
    }

    private int flatten(SoundGraph graph, String prefix, Map<String, Integer> bindings, List<String> stack) {
        if (graph.output() == null || graph.output().isEmpty()) {
            throw new DataException("Sound graph has no output");
        }
        return new Scope(graph, prefix, bindings, stack).reference(graph.output());
    }

    private int constant(float value) {
        int bits = Float.floatToRawIntBits(value);
        Integer existing = constantWires.get(bits);
        if (existing != null) {
            return existing;
        }
        int wire = wireCount++;
        constantWires.put(bits, wire);
        constantValues.add(value);
        constantIndices.add(wire);
        return wire;
    }

    private record ResolvedNode(List<String> outputs, int[] wires) {
    }

    private final class Scope {

        private final SoundGraph graph;
        private final String prefix;
        private final Map<String, Integer> bindings;
        private final List<String> stack;
        private final Map<String, ResolvedNode> resolved = new HashMap<>();
        private final Set<String> visiting = new HashSet<>();

        private Scope(SoundGraph graph, String prefix, Map<String, Integer> bindings, List<String> stack) {
            this.graph = graph;
            this.prefix = prefix;
            this.bindings = bindings;
            this.stack = stack;
        }

        private int reference(String reference) {
            int dot = reference.indexOf('.');
            String name = dot < 0 ? reference : reference.substring(0, dot);
            ResolvedNode node = resolve(name);
            if (dot < 0) {
                return node.wires()[0];
            }
            int port = node.outputs().indexOf(reference.substring(dot + 1));
            if (port < 0) {
                throw new DataException("Node " + prefix + name + " has no output " + reference.substring(dot + 1));
            }
            return node.wires()[port];
        }

        private int source(DataNode value, String context) {
            if (value.kind() == DataNode.Kind.NUMBER) {
                return constant(value.asNumber().floatValue());
            }
            if (value.kind() != DataNode.Kind.STRING) {
                throw new DataException(context + " must be a number or a reference");
            }
            String text = value.asString();
            if (!text.startsWith("$")) {
                return reference(text);
            }
            Integer wire = bindings.get(text.substring(1));
            if (wire == null) {
                throw new DataException(context + " uses unknown input " + text);
            }
            return wire;
        }

        private ResolvedNode resolve(String name) {
            ResolvedNode done = resolved.get(name);
            if (done != null) {
                return done;
            }
            if (!visiting.add(name)) {
                throw new DataException("Sound graph has a cycle through node " + prefix + name);
            }
            DataNode definition = graph.nodes() == null ? null : graph.nodes().node().entries().get(name);
            if (definition == null) {
                throw new DataException("Unknown node " + prefix + name);
            }
            DataObject node = DataObject.of(definition);
            ResolvedNode result = node.has("graph") ? resolveGraph(name, node) : resolveTyped(name, node);
            visiting.remove(name);
            resolved.put(name, result);
            return result;
        }

        private ResolvedNode resolveTyped(String name, DataObject node) {
            String path = prefix + name;
            String typeId = node.getString("type", null);
            SoundNodeType type = typeId == null ? null : registry.get(typeId);
            if (type == null) {
                throw new DataException("Node " + path + " has unknown type " + typeId);
            }
            DataNode params = DataNode.object();
            for (String key : node.keys()) {
                if (key.equals("type") || type.inputs().contains(key)) {
                    continue;
                }
                if (!type.hasParam(key)) {
                    throw new DataException("Node " + path + " (" + typeId + ") has no input or parameter " + key);
                }
                params.put(key, node.node().get(key));
            }
            int[] inputs = new int[type.inputs().size()];
            for (int i = 0; i < inputs.length; i++) {
                String port = type.inputs().get(i);
                DataNode value = node.node().get(port);
                if (value != null) {
                    inputs[i] = source(value, path + "." + port);
                } else if (i == type.gateInput()) {
                    inputs[i] = bindings.get(GATE);
                } else {
                    inputs[i] = constant(type.defaultValue(i));
                }
            }
            if (compiled.size() >= MAX_NODES) {
                throw new DataException("Sound graph has more than " + MAX_NODES + " nodes");
            }
            DataObject paramObject = DataObject.of(params);
            memory += type.memory(paramObject);
            if (memory > MAX_MEMORY_SAMPLES || memory < 0) {
                throw new DataException("Sound graph uses more than " + MAX_MEMORY_SAMPLES + " samples of delay memory");
            }
            type.create(paramObject, new SoundRandom(0));
            int[] outputs = new int[type.outputs().size()];
            for (int i = 0; i < outputs.length; i++) {
                outputs[i] = wireCount++;
            }
            boolean gated = type.gateInput() >= 0 && inputs[type.gateInput()] == 0;
            compiled.add(new SoundDefinition.CompiledNode(type, paramObject, path, inputs, outputs, gated));
            return new ResolvedNode(type.outputs(), outputs);
        }

        private ResolvedNode resolveGraph(String name, DataObject node) {
            String path = prefix + name;
            String graphId = node.getString("graph", null);
            if (stack.contains(graphId)) {
                throw new DataException("Sound graph " + graphId + " embeds itself");
            }
            if (stack.size() >= MAX_DEPTH) {
                throw new DataException("Sound graphs are nested more than " + MAX_DEPTH + " deep");
            }
            SoundGraph child = resolver.apply(graphId);
            if (child == null) {
                throw new DataException("Node " + path + " embeds unknown graph " + graphId);
            }
            SoundInput[] childInputs = readInputs(child);
            Map<String, Integer> childBindings = new HashMap<>();
            childBindings.put(GATE, bindings.get(GATE));
            for (SoundInput input : childInputs) {
                DataNode value = node.node().get(input.name());
                childBindings.put(input.name(), value == null ? constant(input.defaultValue()) : source(value, path + "." + input.name()));
            }
            for (String key : node.keys()) {
                if (!key.equals("graph") && !childBindings.containsKey(key)) {
                    throw new DataException("Node " + path + " sets unknown input " + key + " of " + graphId);
                }
            }
            List<String> childStack = new ArrayList<>(stack);
            childStack.add(graphId);
            int output = flatten(child, path + "/", childBindings, childStack);
            return new ResolvedNode(List.of("out"), new int[]{output});
        }
    }
}
