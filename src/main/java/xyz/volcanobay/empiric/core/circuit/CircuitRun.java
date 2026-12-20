package xyz.volcanobay.empiric.core.circuit;

import xyz.volcanobay.empiric.core.EmpiricCore;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One pass through a compiled circuit. Every node downstream of the seeds is active and evaluated in order. A node an
 * active node reads without being reached is evaluated passively, once, for its outputs.
 * <p>
 * Hosts extend this to give nodes their world: where state is saved ({@link #storedState}, {@link #storeState}), how
 * changes are applied ({@link #apply}) and the host itself. Nothing here is thread-safe, and nothing needs to be: a run
 * belongs to one thread, and parallel hosts run separate runs.
 */
public class CircuitRun implements NodeRun {

    protected final CompiledCircuit circuit;
    private final CircuitBudget budget;
    private final String statePrefix;
    private final int depth;
    private final String event;
    private final boolean tick;
    private final boolean[] active;
    private final boolean[] done;
    private final Object[][] values;
    private final Object[][] passive;
    private Map<String, Object> arguments = Map.of();
    private final Map<String, Object> results = new LinkedHashMap<>();
    private int current;
    private boolean currentActive;
    private Object[] outputs;
    private boolean frame;

    /**
     * @param event the event the run starts on, or null
     * @param tick true if the run is a tick
     */
    public CircuitRun(CompiledCircuit circuit, CircuitBudget budget, String event, boolean tick) {
        this(circuit, budget, event, tick, "", 0);
    }

    /**
     * For {@link #inner}: a run of a called circuit, sharing the caller's budget.
     */
    protected CircuitRun(CompiledCircuit circuit, CircuitRun caller, String statePrefix) {
        this(circuit, caller.budget, caller.event, caller.tick, statePrefix, caller.depth + 1);
        this.frame = caller.frame;
    }

    private CircuitRun(CompiledCircuit circuit, CircuitBudget budget, String event, boolean tick, String statePrefix, int depth) {
        this.circuit = circuit;
        this.budget = budget;
        this.event = event;
        this.tick = tick;
        this.statePrefix = statePrefix;
        this.depth = depth;
        int size = circuit.size();
        this.active = new boolean[size];
        this.done = new boolean[size];
        this.values = new Object[size][];
        this.passive = new Object[size][];
    }

    /**
     * Runs every node downstream of the seeds.
     *
     * @return false if the budget ran out before the run finished
     */
    public final boolean run(int[] seeds) {
        int[] stack = new int[circuit.size() + seeds.length];
        int top = 0;
        for (int seed : seeds) {
            if (!active[seed]) {
                active[seed] = true;
                stack[top++] = seed;
            }
        }
        while (top > 0) {
            for (int next : circuit.downstream.get(stack[--top])) {
                if (!active[next]) {
                    active[next] = true;
                    stack[top++] = next;
                }
            }
        }
        for (int i = 0; i < circuit.size(); i++) {
            if (active[i]) {
                if (budget.exhausted()) {
                    return false;
                }
                values[i] = evaluate(i, true);
                done[i] = true;
            }
        }
        return !budget.exhausted();
    }

    /**
     * Runs a frame pass: only the nodes that run every frame, and nothing downstream of them. See
     * {@link NodeRun#isFrame}.
     *
     * @return false if the budget ran out before the pass finished
     */
    public final boolean runFrame() {
        frame = true;
        for (int node : circuit.framers) {
            active[node] = true;
        }
        for (int node : circuit.framers) {
            if (budget.exhausted()) {
                return false;
            }
            values[node] = evaluate(node, true);
            done[node] = true;
        }
        return !budget.exhausted();
    }

    public CircuitBudget budget() {
        return budget;
    }

    /**
     * The key a node's state is saved under, which includes the {@code call} nodes the run is nested in.
     */
    protected final String stateKey(int index) {
        return statePrefix + circuit.stateKey(index);
    }

    /**
     * The state saved for this key, or null. Hosts override this to read their saved node states.
     */
    protected String storedState(String key) {
        return null;
    }

    /**
     * Saves a node's state, or forgets it when {@code value} is null. Only called for active nodes.
     */
    protected void storeState(String key, String value) {
    }

    /**
     * Applies a change to the world. By default it runs at once. A host in a parallel wave queues it instead.
     */
    protected void apply(Runnable change) {
        change.run();
    }

    /**
     * Reports a node that threw.
     */
    protected void failed(CircuitNode node, RuntimeException e) {
        EmpiricCore.modules().reportError("Circuit node " + node.id + " (" + node.type + ") failed", e);
    }

    /**
     * Makes the run for a called circuit. Hosts override this so the inner run has the same host.
     */
    protected CircuitRun inner(CompiledCircuit inner, String statePrefix) {
        return new CircuitRun(inner, this, statePrefix);
    }

    private Object[] evaluate(int index, boolean isActive) {
        if (!budget.spend()) {
            return defaults(index);
        }
        int savedIndex = current;
        boolean savedActive = currentActive;
        Object[] savedOutputs = outputs;
        current = index;
        currentActive = isActive;
        outputs = defaults(index);
        try {
            circuit.evaluators[index].evaluate(this);
        } catch (RuntimeException e) {
            failed(circuit.nodes[index], e);
        }
        Object[] result = outputs;
        current = savedIndex;
        currentActive = savedActive;
        outputs = savedOutputs;
        return result;
    }

    private Object[] defaults(int index) {
        String[] kinds = circuit.outputKinds[index];
        Object[] initial = new Object[kinds.length];
        for (int i = 0; i < kinds.length; i++) {
            initial[i] = CircuitKinds.initial(kinds[i]);
        }
        return initial;
    }

    private Object[] valuesOf(int index) {
        if (active[index]) {
            return done[index] ? values[index] : evaluate(index, false);
        }
        if (passive[index] == null) {
            passive[index] = evaluate(index, false);
        }
        return passive[index];
    }

    /**
     * What the caller fed into this run's {@code inputs} node.
     */
    Object argument(String port) {
        return arguments.get(port);
    }

    /**
     * Records what reached this run's {@code outputs} node.
     */
    void result(String port, Object value) {
        results.put(port, value);
    }

    @Override
    public final CircuitNode node() {
        return circuit.nodes[current];
    }

    @Override
    public final Object prepared() {
        return circuit.prepared[current];
    }

    @Override
    public final boolean isActive() {
        return currentActive;
    }

    @Override
    public final String event() {
        return event;
    }

    @Override
    public final boolean isTick() {
        return tick;
    }

    @Override
    public final boolean isFrame() {
        return frame;
    }

    @Override
    public final Object input(String port) {
        int index = indexOf(circuit.inputs[current], port);
        if (index < 0) {
            return null;
        }
        CompiledCircuit.Source source = circuit.sources[current][index];
        if (source == null) {
            return circuit.nodes[current].values.get(port);
        }
        return valuesOf(source.node())[source.output()];
    }

    @Override
    public final boolean bool(String port) {
        return CircuitKinds.asBool(input(port));
    }

    @Override
    public final double number(String port, double fallback) {
        return CircuitKinds.asNumber(input(port), fallback);
    }

    @Override
    public final String text(String port, String fallback) {
        Object value = input(port);
        return value == null ? fallback : CircuitKinds.asText(value);
    }

    @Override
    public final boolean pulsed(String port) {
        return CircuitKinds.asBool(input(port));
    }

    @Override
    public final void output(String port, Object value) {
        int index = indexOf(circuit.outputs[current], port);
        if (index >= 0) {
            outputs[index] = value instanceof Number number ? (Object) number.doubleValue() : value;
        }
    }

    @Override
    public final void pulse(String port) {
        output(port, Boolean.TRUE);
    }

    @Override
    public final String key() {
        return stateKey(current);
    }

    @Override
    public String state() {
        return storedState(stateKey(current));
    }

    @Override
    public void setState(String value) {
        if (currentActive && !frame) {
            storeState(stateKey(current), value);
        }
    }

    @Override
    public final void later(Runnable change) {
        if (currentActive && !frame) {
            apply(change);
        }
    }

    @Override
    public final Map<String, Object> call(CompiledCircuit called, Map<String, Object> inputs) {
        if (depth + 1 > budget.maxDepth()) {
            failed(node(), new IllegalStateException("calls nest deeper than " + budget.maxDepth()));
            return Map.of();
        }
        CircuitRun run = inner(called, stateKey(current) + "/");
        run.arguments = inputs;
        if (frame) {
            run.runFrame();
        } else {
            run.run(called.inputNode >= 0 ? new int[]{called.inputNode} : called.all());
        }
        return run.results;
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
