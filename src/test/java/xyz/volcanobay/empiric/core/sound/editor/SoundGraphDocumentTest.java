package xyz.volcanobay.empiric.core.sound.editor;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.data.DataException;
import xyz.volcanobay.empiric.core.data.TestJson;
import xyz.volcanobay.empiric.core.data.tree.DataNode;
import xyz.volcanobay.empiric.core.data.value.DataObject;
import xyz.volcanobay.empiric.core.sound.SoundDefinition;
import xyz.volcanobay.empiric.core.sound.SoundEngine;
import xyz.volcanobay.empiric.core.sound.SoundGraph;
import xyz.volcanobay.empiric.core.sound.SoundNodeRegistry;
import xyz.volcanobay.empiric.core.sound.SoundNodeType;
import xyz.volcanobay.empiric.core.circuit.CircuitNode;
import xyz.volcanobay.empiric.core.ui.graph.GraphPalette;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SoundGraphDocumentTest {

    private static final String GRAPH = """
            {'inputs': {'pitch': {'min': 0.5, 'max': 2, 'default': 1, 'unit': 'x', 'smoothing': 0.01}, 'level': {'min': 0, 'max': 1, 'default': 0.5}},
             'nodes': {
               'env': {'type': 'empiric:adsr', 'attack': 0.01, 'release': 0.1},
               'burst': {'type': 'empiric:envelope', 'points': [[0.001, 1], [0.01, 0]]},
               'noise': {'type': 'empiric:white_noise', 'amplitude': 'burst'},
               'body': {'type': 'empiric:modal', 'in': 'noise', 'pitch': '$pitch', 'modes': [{'frequency': 300, 'decay': 0.2, 'gain': 1}]},
               'band': {'type': 'empiric:svf', 'in': 'body', 'frequency': 1500, 'q': 1.2},
               'shaped': {'type': 'empiric:multiply', 'a': 'band.band', 'b': 'env'},
               'out': {'type': 'empiric:multiply', 'a': 'shaped', 'b': '$level'}},
             'output': 'out', 'tail': 0.3}
            """;

    private final SoundNodeRegistry registry = SoundNodeRegistry.withBuiltins();

    private SoundGraph parse(String json) {
        DataObject root = DataObject.of(TestJson.parse(json));
        return new SoundGraph(root.getObject("inputs"), root.getObject("nodes"), root.getString("output", ""), root.getDouble("tail", 0));
    }

    private float[] render(SoundGraph graph) {
        SoundEngine engine = new SoundEngine();
        engine.play(SoundDefinition.compile(graph, registry), 42, 0);
        return engine.renderOffline(4800);
    }

    private CircuitNode named(SoundGraphDocument document, String name) {
        for (CircuitNode node : document.graph().nodes) {
            if (name.equals(node.values.get("name"))) {
                return node;
            }
        }
        throw new AssertionError("No node " + name);
    }

    @Test
    void roundTripKeepsTheSoundExactly() {
        SoundGraph source = parse(GRAPH);
        SoundGraph edited = SoundGraphDocument.of(source, registry).toGraph();
        assertTrue(Arrays.equals(render(source), render(edited)));
        assertEquals(0.3, edited.tail(), 1e-9);
        assertEquals("x", edited.inputs().getObject("pitch").getString("unit", ""));
    }

    @Test
    void roundTripIsStable() {
        SoundGraph once = SoundGraphDocument.of(parse(GRAPH), registry).toGraph();
        SoundGraph twice = SoundGraphDocument.of(once, registry).toGraph();
        assertEquals(once.nodes().node(), twice.nodes().node());
        assertEquals(once.inputs().node(), twice.inputs().node());
    }

    @Test
    void editingANodeChangesTheSound() {
        SoundGraph source = parse(GRAPH);
        SoundGraphDocument document = SoundGraphDocument.of(source, registry);
        named(document, "band").set("frequency", 4000.0);
        assertFalse(Arrays.equals(render(source), render(document.toGraph())));
    }

    @Test
    void everyNodeTypeCompilesWhenAddedFresh() {
        for (SoundNodeType type : registry.types()) {
            SoundGraphDocument document = SoundGraphDocument.of(SoundGraph.DEFAULT, registry);
            CircuitNode node = document.graph().add(type.id(), 0, 0);
            CircuitNode output = document.graph().nodes.getFirst();
            document.graph().connect(node.id, type.outputs().getFirst(), output.id, "in");
            assertNotNull(SoundDefinition.compile(document.toGraph(), registry), type.id());
        }
    }

    @Test
    void paletteCoversEveryNodeType() {
        GraphPalette palette = SoundGraphDocument.createPalette("test:sound_document", registry);
        for (SoundNodeType type : registry.types()) {
            assertNotNull(palette.type(type.id()), type.id());
            assertEquals(type.inputs().size(), palette.type(type.id()).inputs().size());
        }
        assertNotNull(palette.type(SoundGraphDocument.OUTPUT));
    }

    @Test
    void paramsCanBeEdited() {
        SoundGraphDocument document = SoundGraphDocument.of(parse(GRAPH), registry);
        CircuitNode body = named(document, "body");
        DataNode changed = TestJson.parse("{'modes': [{'frequency': 900, 'decay': 0.1, 'gain': 1}]}");
        document.setParams(body.id, changed);
        assertTrue(document.hasParams(body));
        assertFalse(Arrays.equals(render(parse(GRAPH)), render(document.toGraph())));
    }

    @Test
    void badGraphsAreRejected() {
        SoundGraphDocument duplicate = SoundGraphDocument.of(parse(GRAPH), registry);
        named(duplicate, "level").set("name", "pitch");
        assertThrows(DataException.class, duplicate::toGraph);

        SoundGraphDocument direct = SoundGraphDocument.of(parse(GRAPH), registry);
        CircuitNode output = null;
        for (CircuitNode node : direct.graph().nodes) {
            if (node.type.equals(SoundGraphDocument.OUTPUT)) {
                output = node;
            }
        }
        direct.graph().connect(named(direct, "pitch").id, "out", output.id, "in");
        assertThrows(DataException.class, direct::toGraph);

        SoundGraph embedded = parse("{'inputs': {}, 'nodes': {'a': {'graph': 'test:other'}}, 'output': 'a'}");
        assertFalse(SoundGraphDocument.isEditable(embedded));
        assertThrows(DataException.class, () -> SoundGraphDocument.of(embedded, registry));
    }
}
