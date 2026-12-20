package xyz.volcanobay.empiric.core.circuit;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Checks a circuit against its node types and sorts it into evaluation order.
 */
public final class CircuitCompiler {

    private CircuitCompiler() {
    }

    /**
     * Compiles a circuit, or returns null and adds the reasons to {@code problems}.
     *
     * @param types finds a node type by id, or null for an unknown one
     */
    public static CompiledCircuit compile(Circuit circuit, Function<String, NodeType> types, List<String> problems) {
        int before = problems.size();
        Map<Integer, CircuitNode> nodes = new LinkedHashMap<>();
        Map<Integer, NodeType> nodeTypes = new HashMap<>();
        Map<Integer, Object> prepared = new HashMap<>();
        for (CircuitNode node : circuit.nodes) {
            if (nodes.putIfAbsent(node.id, node) != null) {
                problems.add("node " + node.id + ": the id is used by more than one node");
                continue;
            }
            NodeType type = types.apply(node.type);
            if (type == null) {
                problems.add(label(node) + ": no such node type");
                continue;
            }
            if (type.evaluator() == null) {
                problems.add(label(node) + ": the node type has no behavior");
                continue;
            }
            List<String> own = new ArrayList<>();
            Object value = type.evaluator().prepare(node, own);
            for (String problem : own) {
                problems.add(label(node) + ": " + problem);
            }
            nodeTypes.put(node.id, type);
            prepared.put(node.id, value);
        }
        List<CircuitLink> links = new ArrayList<>();
        Set<String> inputs = new HashSet<>();
        for (CircuitLink link : circuit.links) {
            String name = link.from + ":" + link.output + " to " + link.to + ":" + link.input;
            if (!nodes.containsKey(link.from) || !nodes.containsKey(link.to)) {
                problems.add("link " + name + ": a node of the link doesn't exist");
                continue;
            }
            NodeType from = nodeTypes.get(link.from);
            NodeType to = nodeTypes.get(link.to);
            if (from == null || to == null) {
                continue;
            }
            CircuitPort output = from.output(nodes.get(link.from), link.output);
            CircuitPort input = to.input(nodes.get(link.to), link.input);
            if (output == null) {
                problems.add("link " + name + ": " + label(nodes.get(link.from)) + " has no output " + link.output);
                continue;
            }
            if (input == null) {
                problems.add("link " + name + ": " + label(nodes.get(link.to)) + " has no input " + link.input);
                continue;
            }
            if (!input.accepts(output)) {
                problems.add("link " + name + ": joins a " + output.kind() + " output to a " + input.kind() + " input");
                continue;
            }
            if (!inputs.add(link.to + ":" + link.input)) {
                problems.add("link " + name + ": the input has more than one link");
                continue;
            }
            links.add(link);
        }
        List<Integer> ids = new ArrayList<>(nodeTypes.keySet());
        Set<Integer> stuck = new LinkedHashSet<>();
        List<Integer> order = sort(ids, links, nodeTypes, false, stuck);
        if (order == null) {
            stuck.clear();
            order = sort(ids, links, nodeTypes, true, stuck);
            if (order == null) {
                problems.add("the nodes " + stuck + " form a loop that no latch, flip or delay breaks");
            }
        }
        if (problems.size() > before || order == null) {
            return null;
        }
        return build(order, nodes, nodeTypes, prepared, links);
    }

    private static String label(CircuitNode node) {
        return "node " + node.id + " (" + node.type + ")";
    }

    private static List<Integer> sort(List<Integer> ids, List<CircuitLink> links, Map<Integer, NodeType> types, boolean skipMemory, Set<Integer> stuck) {
        Map<Integer, Integer> waiting = new LinkedHashMap<>();
        Map<Integer, List<Integer>> next = new HashMap<>();
        for (int id : ids) {
            waiting.put(id, 0);
        }
        for (CircuitLink link : links) {
            if (skipMemory && types.get(link.from).evaluator().isMemory()) {
                continue;
            }
            waiting.merge(link.to, 1, Integer::sum);
            next.computeIfAbsent(link.from, key -> new ArrayList<>()).add(link.to);
        }
        List<Integer> order = new ArrayList<>();
        List<Integer> ready = new ArrayList<>();
        for (int id : ids) {
            if (waiting.get(id) == 0) {
                ready.add(id);
            }
        }
        for (int i = 0; i < ready.size(); i++) {
            int id = ready.get(i);
            order.add(id);
            for (int target : next.getOrDefault(id, List.of())) {
                if (waiting.merge(target, -1, Integer::sum) == 0) {
                    ready.add(target);
                }
            }
        }
        if (order.size() == ids.size()) {
            return order;
        }
        for (int id : ids) {
            if (!order.contains(id)) {
                stuck.add(id);
            }
        }
        return null;
    }

    private static CompiledCircuit build(List<Integer> order, Map<Integer, CircuitNode> nodes, Map<Integer, NodeType> types, Map<Integer, Object> prepared, List<CircuitLink> links) {
        int count = order.size();
        Map<Integer, Integer> index = new HashMap<>();
        for (int i = 0; i < count; i++) {
            index.put(order.get(i), i);
        }
        CircuitNode[] sorted = new CircuitNode[count];
        NodeEvaluator[] evaluators = new NodeEvaluator[count];
        Object[] sortedPrepared = new Object[count];
        String[][] inputs = new String[count][];
        CompiledCircuit.Source[][] sources = new CompiledCircuit.Source[count][];
        String[][] outputs = new String[count][];
        String[][] outputKinds = new String[count][];
        List<List<Integer>> downstream = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            int id = order.get(i);
            NodeType type = types.get(id);
            CircuitNode node = nodes.get(id);
            sorted[i] = node;
            evaluators[i] = type.evaluator();
            sortedPrepared[i] = prepared.get(id);
            List<CircuitPort> in = type.inputs(node);
            List<CircuitPort> out = type.outputs(node);
            inputs[i] = new String[in.size()];
            sources[i] = new CompiledCircuit.Source[in.size()];
            for (int p = 0; p < in.size(); p++) {
                inputs[i][p] = in.get(p).id();
            }
            outputs[i] = new String[out.size()];
            outputKinds[i] = new String[out.size()];
            for (int p = 0; p < out.size(); p++) {
                outputs[i][p] = out.get(p).id();
                outputKinds[i][p] = out.get(p).kind();
            }
            downstream.add(new ArrayList<>());
        }
        for (CircuitLink link : links) {
            int from = index.get(link.from);
            int to = index.get(link.to);
            int input = indexOf(inputs[to], link.input);
            int output = indexOf(outputs[from], link.output);
            if (input < 0 || output < 0) {
                continue;
            }
            sources[to][input] = new CompiledCircuit.Source(from, output);
            if (!downstream.get(from).contains(to)) {
                downstream.get(from).add(to);
            }
        }
        List<int[]> consumers = new ArrayList<>();
        Map<Object, List<Integer>> watched = new LinkedHashMap<>();
        Map<String, List<Integer>> events = new LinkedHashMap<>();
        List<Integer> tickers = new ArrayList<>();
        List<Integer> framers = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            consumers.add(downstream.get(i).stream().mapToInt(Integer::intValue).toArray());
            Object key = evaluators[i].watched(sortedPrepared[i]);
            if (key != null) {
                watched.computeIfAbsent(key, ignored -> new ArrayList<>()).add(i);
            }
            String event = evaluators[i].watchedEvent(sortedPrepared[i]);
            if (event != null) {
                events.computeIfAbsent(event, ignored -> new ArrayList<>()).add(i);
            }
            if (evaluators[i].ticks()) {
                tickers.add(i);
            }
            if (evaluators[i].everyFrame()) {
                framers.add(i);
            }
        }
        return new CompiledCircuit(sorted, evaluators, sortedPrepared, inputs, sources, outputs, outputKinds, consumers, toArrays(watched), toArrays(events), toArray(tickers), toArray(framers));
    }

    private static <K> Map<K, int[]> toArrays(Map<K, List<Integer>> lists) {
        Map<K, int[]> arrays = new LinkedHashMap<>();
        lists.forEach((key, value) -> arrays.put(key, toArray(value)));
        return arrays;
    }

    private static int[] toArray(List<Integer> list) {
        return list.stream().mapToInt(Integer::intValue).toArray();
    }

    private static int indexOf(String[] names, String name) {
        for (int i = 0; i < names.length; i++) {
            if (names[i].equals(name)) {
                return i;
            }
        }
        return -1;
    }
}
