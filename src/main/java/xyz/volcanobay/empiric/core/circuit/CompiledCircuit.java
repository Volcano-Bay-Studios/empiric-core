package xyz.volcanobay.empiric.core.circuit;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A checked circuit in evaluation order, ready to run any number of times on any number of hosts. It holds no per-host
 * state, so one compiled circuit is shared by every host that runs it.
 */
public final class CompiledCircuit {

    record Source(int node, int output) {
    }

    final CircuitNode[] nodes;
    final NodeEvaluator[] evaluators;
    final Object[] prepared;
    final String[][] inputs;
    final Source[][] sources;
    final String[][] outputs;
    final String[][] outputKinds;
    final List<int[]> downstream;
    final Map<Object, int[]> watchSources;
    final Map<String, int[]> eventSources;
    final int[] tickers;
    final int[] framers;
    final int inputNode;
    final int outputNode;
    private final boolean stateful;
    private final boolean mainThread;

    CompiledCircuit(CircuitNode[] nodes, NodeEvaluator[] evaluators, Object[] prepared, String[][] inputs, Source[][] sources, String[][] outputs, String[][] outputKinds, List<int[]> downstream, Map<Object, int[]> watchSources, Map<String, int[]> eventSources, int[] tickers, int[] framers) {
        this.nodes = nodes;
        this.evaluators = evaluators;
        this.prepared = prepared;
        this.inputs = inputs;
        this.sources = sources;
        this.outputs = outputs;
        this.outputKinds = outputKinds;
        this.downstream = downstream;
        this.watchSources = watchSources;
        this.eventSources = eventSources;
        this.tickers = tickers;
        this.framers = framers;
        boolean anyState = false;
        boolean anyMain = false;
        int in = -1;
        int out = -1;
        for (int i = 0; i < nodes.length; i++) {
            anyState |= evaluators[i].isStateful();
            anyMain |= evaluators[i].mainThread();
            if (nodes[i].type.equals(CircuitNodes.INPUTS)) {
                in = i;
            } else if (nodes[i].type.equals(CircuitNodes.OUTPUTS)) {
                out = i;
            }
        }
        this.stateful = anyState;
        this.mainThread = anyMain;
        this.inputNode = in;
        this.outputNode = out;
    }

    public int size() {
        return nodes.length;
    }

    public CircuitNode node(int index) {
        return nodes[index];
    }

    public NodeEvaluator evaluator(int index) {
        return evaluators[index];
    }

    public boolean isStateful() {
        return stateful;
    }

    /**
     * True if a node needs the host's main thread, so the circuit can't run on a worker.
     */
    public boolean mainThread() {
        return mainThread;
    }

    /**
     * The nodes that run on ticks, by index.
     */
    public int[] tickers() {
        return tickers.clone();
    }

    /**
     * The nodes that run in frame passes, by index.
     */
    public int[] framers() {
        return framers.clone();
    }

    /**
     * True if any node runs in frame passes.
     */
    public boolean hasFramers() {
        return framers.length > 0;
    }

    /**
     * The nodes to start from when a watched key changes, or null.
     */
    public int[] watching(Object key) {
        return watchSources.get(key);
    }

    /**
     * The nodes to start from when the named event arrives, or null.
     */
    public int[] listening(String event) {
        return eventSources.get(event);
    }

    public Set<Object> watched() {
        return watchSources.keySet();
    }

    public Set<String> events() {
        return eventSources.keySet();
    }

    /**
     * Every node, for a run that starts the whole circuit.
     */
    public int[] all() {
        int[] all = new int[nodes.length];
        for (int i = 0; i < all.length; i++) {
            all[i] = i;
        }
        return all;
    }

    /**
     * The key a node's remembered state is saved under.
     */
    public String stateKey(int index) {
        return String.valueOf(nodes[index].id);
    }
}
