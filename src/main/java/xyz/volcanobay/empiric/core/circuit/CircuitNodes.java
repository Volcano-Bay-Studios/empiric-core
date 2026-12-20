package xyz.volcanobay.empiric.core.circuit;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The node types every circuit host can offer: the boundary of a called circuit, calling one, branching a chain and
 * building or reading records. Hosts add them to their own palette, along with their own nodes.
 */
public final class CircuitNodes {

    /**
     * Where a called circuit's inputs arrive. Its {@code ports} setting lists them as {@code name:kind}, separated by
     * commas, such as {@code in:pulse,bullet:module,at:frame}.
     */
    public static final String INPUTS = "inputs";
    /**
     * Where a called circuit's results leave, with the same {@code ports} setting as {@link #INPUTS}.
     */
    public static final String OUTPUTS = "outputs";
    public static final String CALL = "call";
    public static final String BRANCH = "branch";
    public static final String RECORD = "record";
    public static final String GET = "get";

    /**
     * Finds circuits by id for {@code call} nodes, such as a game's behaviour files.
     */
    public interface Library {

        /**
         * The circuit as written, for its boundary ports, or null.
         */
        Circuit source(String id);

        /**
         * The circuit compiled, or null if it doesn't compile.
         */
        CompiledCircuit compiled(String id);
    }

    private CircuitNodes() {
    }

    public static NodeType inputs() {
        return NodeType.of(INPUTS)
                .dynamicOutputs(CircuitPort.ANY, CircuitNodes::declared)
                .evaluator(run -> {
                    CircuitRun circuitRun = (CircuitRun) run;
                    for (CircuitPort port : declared(run.node())) {
                        run.output(port.id(), circuitRun.argument(port.id()));
                    }
                });
    }

    public static NodeType outputs() {
        return NodeType.of(OUTPUTS)
                .dynamicInputs(CircuitPort.ANY, CircuitNodes::declared)
                .evaluator(run -> {
                    CircuitRun circuitRun = (CircuitRun) run;
                    for (CircuitPort port : declared(run.node())) {
                        circuitRun.result(port.id(), run.input(port.id()));
                    }
                });
    }

    /**
     * A node that runs another circuit, named by its {@code circuit} setting. Its ports are that circuit's boundary
     * ports.
     */
    public static NodeType call(Library library) {
        return NodeType.of(CALL)
                .dynamicInputs(CircuitPort.ANY, node -> boundary(library, node, INPUTS))
                .dynamicOutputs(CircuitPort.ANY, node -> boundary(library, node, OUTPUTS))
                .evaluator(new NodeEvaluator() {
                    @Override
                    public Object prepare(CircuitNode node, List<String> problems) {
                        String id = node.text("circuit", "");
                        if (id.isEmpty()) {
                            problems.add("no circuit to call");
                        } else if (library.source(id) == null) {
                            problems.add("no circuit " + id);
                        }
                        return id;
                    }

                    @Override
                    public void evaluate(NodeRun run) {
                        CompiledCircuit called = library.compiled((String) run.prepared());
                        if (called == null || !run.isActive() || run.isFrame() && !called.hasFramers()) {
                            return;
                        }
                        Map<String, Object> inputs = new LinkedHashMap<>();
                        for (CircuitPort port : boundary(library, run.node(), INPUTS)) {
                            inputs.put(port.id(), run.input(port.id()));
                        }
                        run.call(called, inputs).forEach(run::output);
                    }

                    @Override
                    public boolean isStateful() {
                        return true;
                    }

                    // The called circuit may have nodes that run every frame
                    @Override
                    public boolean everyFrame() {
                        return true;
                    }
                });
    }

    /**
     * Turns an {@code in} pulse into a {@code true} or {@code false} pulse by its {@code condition}.
     */
    public static NodeType branch() {
        return NodeType.of(BRANCH)
                .input("in", CircuitKinds.PULSE)
                .input("condition", CircuitKinds.BOOL)
                .output("true", CircuitKinds.PULSE)
                .output("false", CircuitKinds.PULSE)
                .evaluator(run -> {
                    if (run.pulsed("in")) {
                        run.pulse(run.bool("condition") ? "true" : "false");
                    }
                });
    }

    /**
     * Builds a record of the type in its {@code type} setting from the fields in its {@code ports} setting.
     */
    public static NodeType record() {
        return NodeType.of(RECORD)
                .dynamicInputs(CircuitPort.ANY, CircuitNodes::declared)
                .output("record", CircuitKinds.RECORD)
                .evaluator(run -> {
                    Map<String, Object> fields = new LinkedHashMap<>();
                    for (CircuitPort port : declared(run.node())) {
                        fields.put(port.id(), run.input(port.id()));
                    }
                    run.output("record", new CircuitRecord(run.node().text("type", ""), fields));
                });
    }

    /**
     * Reads the field in its {@code field} setting from a record, or gives null.
     */
    public static NodeType get() {
        return NodeType.of(GET)
                .input("record", CircuitKinds.RECORD)
                .output("out", CircuitPort.ANY)
                .evaluator(run -> {
                    if (run.input("record") instanceof CircuitRecord record) {
                        run.output("out", record.get(run.node().text("field", "")));
                    }
                });
    }

    /**
     * The ports a node lists in its {@code ports} setting, as {@code name:kind} separated by commas. A name with no
     * kind takes any value.
     */
    public static List<CircuitPort> declared(CircuitNode node) {
        List<CircuitPort> ports = new ArrayList<>();
        for (String entry : node.text("ports", "").split(",")) {
            String trimmed = entry.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            int colon = trimmed.indexOf(':');
            String name = colon < 0 ? trimmed : trimmed.substring(0, colon).trim();
            String kind = colon < 0 ? CircuitPort.ANY : trimmed.substring(colon + 1).trim();
            ports.add(CircuitPort.of(name, kind));
        }
        return ports;
    }

    private static List<CircuitPort> boundary(Library library, CircuitNode node, String side) {
        Circuit source = library.source(node.text("circuit", ""));
        if (source == null) {
            return List.of();
        }
        for (CircuitNode inner : source.nodes) {
            if (inner.type.equals(side)) {
                return declared(inner);
            }
        }
        return List.of();
    }
}
