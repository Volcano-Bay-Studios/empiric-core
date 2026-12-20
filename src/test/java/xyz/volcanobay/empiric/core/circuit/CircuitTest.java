package xyz.volcanobay.empiric.core.circuit;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CircuitTest {

    private final Map<String, NodeType> types = new HashMap<>();
    private final List<Object> seen = new ArrayList<>();

    CircuitTest() {
        add(CircuitNodes.inputs());
        add(CircuitNodes.outputs());
        add(CircuitNodes.branch());
        add(CircuitNodes.record());
        add(CircuitNodes.get());
        add(NodeType.of("start").output("out", CircuitKinds.PULSE).evaluator(run -> run.pulse("out")));
        add(NodeType.of("number").output("value", CircuitKinds.NUMBER).evaluator(run -> run.output("value", run.node().number("value", 0))));
        add(NodeType.of("add").input("a", CircuitKinds.NUMBER).input("b", CircuitKinds.NUMBER).output("sum", CircuitKinds.NUMBER)
                .evaluator(run -> run.output("sum", run.number("a", 0) + run.number("b", 0))));
        add(NodeType.of("log").input("in", CircuitKinds.PULSE).input("value", CircuitPort.ANY).output("then", CircuitKinds.PULSE)
                .evaluator(run -> {
                    if (run.pulsed("in")) {
                        run.later(() -> seen.add(run.input("value")));
                        run.pulse("then");
                    }
                }));
    }

    private void add(NodeType type) {
        types.put(type.id(), type);
    }

    private CompiledCircuit compile(Circuit circuit) {
        List<String> problems = new ArrayList<>();
        CompiledCircuit compiled = CircuitCompiler.compile(circuit, types::get, problems);
        assertTrue(problems.isEmpty(), problems.toString());
        return compiled;
    }

    @Test
    void chainRunsInOrderAndDataIsReadWhenReached() {
        Circuit circuit = new Circuit();
        CircuitNode start = circuit.add("start", 0, 0);
        CircuitNode one = circuit.add("number", 0, 0);
        one.set("value", 2);
        CircuitNode two = circuit.add("number", 0, 0);
        two.set("value", 3);
        CircuitNode sum = circuit.add("add", 0, 0);
        CircuitNode first = circuit.add("log", 0, 0);
        CircuitNode second = circuit.add("log", 0, 0);
        circuit.connect(one.id, "value", sum.id, "a");
        circuit.connect(two.id, "value", sum.id, "b");
        circuit.connect(start.id, "out", first.id, "in");
        circuit.connect(sum.id, "sum", first.id, "value");
        circuit.connect(first.id, "then", second.id, "in");
        second.set("value", "done");
        CompiledCircuit compiled = compile(circuit);
        assertTrue(new CircuitRun(compiled, CircuitBudget.standard(), null, false).run(new int[]{0}));
        assertEquals(List.of(5.0, "done"), seen);
    }

    @Test
    void branchPicksOnePulse() {
        Circuit circuit = new Circuit();
        CircuitNode start = circuit.add("start", 0, 0);
        CircuitNode branch = circuit.add("branch", 0, 0);
        branch.set("condition", "false");
        CircuitNode yes = circuit.add("log", 0, 0);
        yes.set("value", "yes");
        CircuitNode no = circuit.add("log", 0, 0);
        no.set("value", "no");
        circuit.connect(start.id, "out", branch.id, "in");
        circuit.connect(branch.id, "true", yes.id, "in");
        circuit.connect(branch.id, "false", no.id, "in");
        new CircuitRun(compile(circuit), CircuitBudget.standard(), null, false).run(new int[]{0});
        assertEquals(List.of("no"), seen);
    }

    @Test
    void callRunsInnerCircuitWithInputsAndOutputs() {
        Circuit inner = new Circuit();
        CircuitNode in = inner.add(CircuitNodes.INPUTS, 0, 0);
        in.set("ports", "in:pulse,x:number");
        CircuitNode ten = inner.add("number", 0, 0);
        ten.set("value", 10);
        CircuitNode add = inner.add("add", 0, 0);
        CircuitNode out = inner.add(CircuitNodes.OUTPUTS, 0, 0);
        out.set("ports", "then:pulse,y:number");
        inner.connect(in.id, "x", add.id, "a");
        inner.connect(ten.id, "value", add.id, "b");
        inner.connect(add.id, "sum", out.id, "y");
        inner.connect(in.id, "in", out.id, "then");
        CompiledCircuit innerCompiled = compile(inner);
        add(CircuitNodes.call(new CircuitNodes.Library() {
            @Override
            public Circuit source(String id) {
                return id.equals("plus_ten") ? inner : null;
            }

            @Override
            public CompiledCircuit compiled(String id) {
                return id.equals("plus_ten") ? innerCompiled : null;
            }
        }));

        Circuit outer = new Circuit();
        CircuitNode start = outer.add("start", 0, 0);
        CircuitNode five = outer.add("number", 0, 0);
        five.set("value", 5);
        CircuitNode call = outer.add(CircuitNodes.CALL, 0, 0);
        call.set("circuit", "plus_ten");
        CircuitNode log = outer.add("log", 0, 0);
        outer.connect(start.id, "out", call.id, "in");
        outer.connect(five.id, "value", call.id, "x");
        outer.connect(call.id, "then", log.id, "in");
        outer.connect(call.id, "y", log.id, "value");
        new CircuitRun(compile(outer), CircuitBudget.standard(), null, false).run(new int[]{0});
        assertEquals(List.of(15.0), seen);
    }

    @Test
    void framePassRunsOnlyFrameNodesAndChangesNothing() {
        add(NodeType.of("glow").input("in", CircuitKinds.PULSE).input("value", CircuitKinds.NUMBER).output("then", CircuitKinds.PULSE)
                .evaluator(new NodeEvaluator() {
                    @Override
                    public void evaluate(NodeRun run) {
                        if (run.isFrame()) {
                            seen.add(run.number("value", 0));
                            run.setState("lit");
                            run.later(() -> seen.add("changed"));
                        }
                        run.pulse("then");
                    }

                    @Override
                    public boolean everyFrame() {
                        return true;
                    }
                }));
        Circuit circuit = new Circuit();
        CircuitNode start = circuit.add("start", 0, 0);
        CircuitNode one = circuit.add("number", 0, 0);
        one.set("value", 2);
        CircuitNode glow = circuit.add("glow", 0, 0);
        CircuitNode after = circuit.add("log", 0, 0);
        after.set("value", "downstream");
        circuit.connect(start.id, "out", glow.id, "in");
        circuit.connect(one.id, "value", glow.id, "value");
        circuit.connect(glow.id, "then", after.id, "in");
        List<String> stored = new ArrayList<>();
        CircuitRun run = new CircuitRun(compile(circuit), CircuitBudget.standard(), null, false) {
            @Override
            protected void storeState(String key, String value) {
                stored.add(value);
            }
        };
        assertTrue(run.runFrame());
        assertEquals(List.of(2.0), seen);
        assertTrue(stored.isEmpty());
    }

    @Test
    void budgetStopsARunAndSaysSo() {
        Circuit circuit = new Circuit();
        CircuitNode start = circuit.add("start", 0, 0);
        CircuitNode previous = start;
        String port = "out";
        for (int i = 0; i < 10; i++) {
            CircuitNode log = circuit.add("log", 0, 0);
            circuit.connect(previous.id, port, log.id, "in");
            previous = log;
            port = "then";
        }
        CircuitBudget budget = new CircuitBudget(4, 8);
        assertFalse(new CircuitRun(compile(circuit), budget, null, false).run(new int[]{0}));
        assertTrue(budget.exhausted());
        assertEquals(3, seen.size());
    }

    @Test
    void recordsCarryNamedFields() {
        Circuit circuit = new Circuit();
        CircuitNode start = circuit.add("start", 0, 0);
        CircuitNode number = circuit.add("number", 0, 0);
        number.set("value", 7);
        CircuitNode record = circuit.add(CircuitNodes.RECORD, 0, 0);
        record.set("type", "test:packet");
        record.set("ports", "count:number");
        CircuitNode get = circuit.add(CircuitNodes.GET, 0, 0);
        get.set("field", "count");
        CircuitNode log = circuit.add("log", 0, 0);
        circuit.connect(number.id, "value", record.id, "count");
        circuit.connect(record.id, "record", get.id, "record");
        circuit.connect(get.id, "out", log.id, "value");
        circuit.connect(start.id, "out", log.id, "in");
        new CircuitRun(compile(circuit), CircuitBudget.standard(), null, false).run(new int[]{0});
        assertEquals(List.of(7.0), seen);
    }

    @Test
    void badLinksDoNotCompile() {
        Circuit circuit = new Circuit();
        CircuitNode start = circuit.add("start", 0, 0);
        CircuitNode add = circuit.add("add", 0, 0);
        circuit.links.add(new CircuitLink(start.id, "out", add.id, "a"));
        List<String> problems = new ArrayList<>();
        assertNull(CircuitCompiler.compile(circuit, types::get, problems));
        assertNotNull(problems.getFirst());
    }
}
