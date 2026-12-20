package xyz.volcanobay.empiric.core.circuit;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.EmpiricEngine;
import xyz.volcanobay.empiric.core.registry.ClassScanner;
import xyz.volcanobay.empiric.core.registry.RegistrationPlatform;

import java.net.URL;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NodeTypesTest {

    static final List<String> LOG = new ArrayList<>();

    record Split(double whole, double rest) {
    }

    static final class TestNodes {

        @Node(value = "test_split", pure = true)
        static Split split(double value) {
            double whole = Math.floor(value);
            return new Split(whole, value - whole);
        }

        @Node("test_say")
        static String say(String text, NodeRun run) {
            if (text.isEmpty()) {
                return null;
            }
            NodeTypes.later(run, () -> LOG.add(text));
            return text + "!";
        }
    }

    @Nodes
    static final class Registered {

        @Node(value = "test_registered", pure = true)
        static double twice(double value) {
            return value * 2;
        }
    }

    // A mod's classes may come from a loader that can't read core's class files, as when core is a library in its own
    // module layer, so the engine has to know @Nodes without looking it up through that loader
    @Test
    void nodesRegisterWhenTheLoaderCantSeeCore() throws Exception {
        EmpiricEngine engine = new EmpiricEngine();
        ClassLoader hiding = new ClassLoader(NodeTypesTest.class.getClassLoader()) {
            @Override
            public URL getResource(String name) {
                return null;
            }
        };
        engine.registries().platform(new RegistrationPlatform() {
            @Override
            public int rank(String registry) {
                return -1;
            }

            @Override
            public ClassLoader loader(String className) {
                return hiding;
            }
        });
        ClassScanner scanner = new ClassScanner();
        scanner.scan(Registered.class.getResourceAsStream("NodeTypesTest$Registered.class"), "test");
        engine.registries().addScan(scanner.result());
        engine.registries().run(engine.registries()::isCore);
        assertNotNull(NodeTypes.get("test_registered"));
    }

    @Test
    void verbsBecomeNodesAndJava() {
        NodeTypes.read(TestNodes.class);
        NodeType split = NodeTypes.get("test_split");
        assertEquals(List.of("value"), split.inputs().stream().map(CircuitPort::id).toList());
        assertEquals(List.of("whole", "rest"), split.outputs().stream().map(CircuitPort::id).toList());
        NodeType say = NodeTypes.get("test_say");
        assertEquals(List.of("in", "text"), say.inputs().stream().map(CircuitPort::id).toList());
        assertEquals(List.of("out", "then", "none"), say.outputs().stream().map(CircuitPort::id).toList());

        LOG.clear();
        assertEquals("hi!", TestNodes.say("hi", null));
        assertEquals(List.of("hi"), LOG);

        LOG.clear();
        Circuit circuit = new Circuit();
        CircuitNode start = circuit.add("start", 0, 0);
        CircuitNode first = circuit.add("test_say", 0, 0);
        first.set("text", "a");
        CircuitNode second = circuit.add("test_say", 0, 0);
        CircuitNode empty = circuit.add("test_say", 0, 0);
        CircuitNode after = circuit.add("test_say", 0, 0);
        after.set("text", "none");
        circuit.connect(start.id, "out", first.id, "in");
        circuit.connect(first.id, "then", second.id, "in");
        circuit.connect(first.id, "out", second.id, "text");
        circuit.connect(second.id, "then", empty.id, "in");
        circuit.connect(empty.id, "none", after.id, "in");
        NodeType startType = NodeType.of("start").output("out", CircuitKinds.PULSE).evaluator(run -> run.pulse("out"));
        List<String> problems = new ArrayList<>();
        CompiledCircuit compiled = CircuitCompiler.compile(circuit, id -> id.equals("start") ? startType : NodeTypes.get(id), problems);
        assertTrue(problems.isEmpty(), problems.toString());
        new CircuitRun(compiled, CircuitBudget.standard(), null, false).run(new int[]{0});
        assertEquals(List.of("a", "a!", "none"), LOG);
    }
}
