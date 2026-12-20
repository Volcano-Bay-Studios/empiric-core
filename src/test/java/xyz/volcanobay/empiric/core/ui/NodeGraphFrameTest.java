package xyz.volcanobay.empiric.core.ui;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.data.SpecRegistry;
import xyz.volcanobay.empiric.core.data.TestJson;
import xyz.volcanobay.empiric.core.circuit.CircuitFrame;
import xyz.volcanobay.empiric.core.circuit.CircuitNode;
import xyz.volcanobay.empiric.core.ui.graph.GraphNodeType;
import xyz.volcanobay.empiric.core.ui.graph.GraphPalette;
import xyz.volcanobay.empiric.core.circuit.CircuitPort;
import xyz.volcanobay.empiric.core.circuit.Circuit;
import xyz.volcanobay.empiric.core.ui.graph.NodeGraphView;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NodeGraphFrameTest {

    private static GraphPalette palette() {
        GraphPalette palette = GraphPalette.register(new UiRegistry(), "test:frames");
        palette.add(GraphNodeType.of("source").title("Source").label(node -> node.text("name", "")).output("out", CircuitPort.ANY));
        palette.add(GraphNodeType.of("sink").title("Sink").input("in", CircuitPort.ANY));
        return palette;
    }

    @Test
    void framesRoundTrip() {
        SpecRegistry specs = TestJson.specs();
        Circuit graph = new Circuit();
        graph.addFrame(8, 16, 64, 32, "Intake");
        Circuit read = TestJson.read(specs, Circuit.class, TestJson.write(specs, Circuit.class, graph));
        assertEquals(1, read.frames.size());
        CircuitFrame frame = read.frames.getFirst();
        assertEquals("Intake", frame.title);
        assertEquals(64, frame.w);
        assertEquals("accent", frame.color);
    }

    @Test
    void graphWithoutFramesReads() {
        Circuit read = TestJson.read(TestJson.specs(), Circuit.class, "{'nodes':[{'id':1,'type':'source','x':0,'y':0}],'links':[]}");
        assertEquals(1, read.nodes.size());
        assertTrue(read.frames.isEmpty());
    }

    @Test
    void sanitizeDropsBrokenFrames() {
        Circuit graph = new Circuit();
        graph.addFrame(0, 0, 10, 10, "ok");
        graph.addFrame(Float.NaN, 0, 10, 10, "bad");
        assertTrue(graph.sanitize(palette()));
        assertEquals(1, graph.frames.size());
    }

    @Test
    void headerShowsLabel() {
        CircuitNode node = new CircuitNode(1, "source", 0, 0);
        GraphNodeType type = palette().type("source");
        assertEquals("Source", type.headerText(node));
        node.set("name", "speed");
        assertEquals("Source: speed", type.headerText(node));
    }

    @Test
    void tidyPutsConsumersRightOfSources() {
        NodeGraphView view = new NodeGraphView(palette());
        Circuit graph = new Circuit();
        CircuitNode sink = graph.add("sink", 0, 0);
        CircuitNode source = graph.add("source", 100, 40);
        graph.connect(source.id, "out", sink.id, "in");
        view.setValue(graph);
        view.tidy();
        assertNotNull(view.graph().node(source.id));
        assertTrue(source.x < sink.x);
        float sourceX = source.x;
        float sourceY = source.y;
        float sinkX = sink.x;
        float sinkY = sink.y;
        view.tidy();
        assertEquals(sourceX, source.x);
        assertEquals(sourceY, source.y);
        assertEquals(sinkX, sink.x);
        assertEquals(sinkY, sink.y);
    }

    @Test
    void tidyStacksNodesOfOneColumnApart() {
        NodeGraphView view = new NodeGraphView(palette());
        Circuit graph = new Circuit();
        CircuitNode first = graph.add("source", 0, 0);
        CircuitNode second = graph.add("source", 0, 0);
        view.setValue(graph);
        view.tidy();
        assertEquals(first.x, second.x);
        assertTrue(second.y > first.y);
    }
}
