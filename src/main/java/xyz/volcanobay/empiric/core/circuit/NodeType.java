package xyz.volcanobay.empiric.core.circuit;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * What a kind of circuit node connects to and does: its ports and its evaluator. How it looks in an editor is the UI's
 * business and lives elsewhere.
 */
public final class NodeType {

    private final String id;
    private final List<CircuitPort> inputs = new ArrayList<>();
    private final List<CircuitPort> outputs = new ArrayList<>();
    private Function<CircuitNode, List<CircuitPort>> dynamicInputs;
    private String dynamicInputKind;
    private Function<CircuitNode, List<CircuitPort>> dynamicOutputs;
    private String dynamicOutputKind;
    private NodeEvaluator evaluator;

    private NodeType(String id) {
        this.id = id;
    }

    public static NodeType of(String id) {
        return new NodeType(id);
    }

    public NodeType input(String id, String kind) {
        inputs.add(CircuitPort.of(id, kind));
        return this;
    }

    /**
     * An input that exists only while the node's {@code toggle} setting is on.
     */
    public NodeType optionalInput(String id, String label, String kind, String toggle) {
        inputs.add(CircuitPort.optional(id, label, kind, toggle));
        return this;
    }

    public NodeType output(String id, String kind) {
        outputs.add(CircuitPort.of(id, kind));
        return this;
    }

    /**
     * Makes this type's inputs depend on each node's settings.
     *
     * @param kind the kind a port has when only its id is known
     * @param ports the inputs a node has right now
     */
    public NodeType dynamicInputs(String kind, Function<CircuitNode, List<CircuitPort>> ports) {
        this.dynamicInputKind = kind;
        this.dynamicInputs = ports;
        return this;
    }

    /**
     * Makes this type's outputs depend on each node's settings.
     */
    public NodeType dynamicOutputs(String kind, Function<CircuitNode, List<CircuitPort>> ports) {
        this.dynamicOutputKind = kind;
        this.dynamicOutputs = ports;
        return this;
    }

    public NodeType evaluator(NodeEvaluator evaluator) {
        this.evaluator = evaluator;
        return this;
    }

    public String id() {
        return id;
    }

    public NodeEvaluator evaluator() {
        return evaluator;
    }

    public List<CircuitPort> inputs() {
        return List.copyOf(inputs);
    }

    public List<CircuitPort> outputs() {
        return List.copyOf(outputs);
    }

    public List<CircuitPort> inputs(CircuitNode node) {
        if (dynamicInputs != null && node != null) {
            return dynamicInputs.apply(node);
        }
        List<CircuitPort> shown = new ArrayList<>();
        for (CircuitPort port : inputs) {
            if (port.shownOn(node)) {
                shown.add(port);
            }
        }
        return shown;
    }

    public List<CircuitPort> outputs(CircuitNode node) {
        if (dynamicOutputs != null && node != null) {
            return dynamicOutputs.apply(node);
        }
        return List.copyOf(outputs);
    }

    public CircuitPort input(String id) {
        return find(inputs, id, dynamicInputs == null ? null : dynamicInputKind);
    }

    public CircuitPort output(String id) {
        return find(outputs, id, dynamicOutputs == null ? null : dynamicOutputKind);
    }

    public CircuitPort input(CircuitNode node, String id) {
        return find(inputs(node), id, null);
    }

    public CircuitPort output(CircuitNode node, String id) {
        return find(outputs(node), id, null);
    }

    private static CircuitPort find(List<CircuitPort> ports, String id, String fallbackKind) {
        for (CircuitPort port : ports) {
            if (port.id().equals(id)) {
                return port;
            }
        }
        return fallbackKind == null ? null : CircuitPort.of(id, fallbackKind);
    }
}
