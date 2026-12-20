package xyz.volcanobay.empiric.core.sound.editor;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.data.TestJson;
import xyz.volcanobay.empiric.core.sound.SoundDefinition;
import xyz.volcanobay.empiric.core.sound.SoundEngine;
import xyz.volcanobay.empiric.core.sound.SoundGraph;
import xyz.volcanobay.empiric.core.sound.SoundNodeRegistry;
import xyz.volcanobay.empiric.core.circuit.CircuitNode;

import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SoundDocumentEditsTest {

    private final SoundNodeRegistry registry = SoundNodeRegistry.withBuiltins();

    private static SoundGraph parse(String json) {
        return TestJson.read(TestJson.specs(), SoundGraph.class, json);
    }

    private static final SoundGraph CHILD = parse("{'inputs': {'level': {'min': 0, 'max': 1, 'default': 0.5}}, 'nodes': {'o': {'type': 'empiric:sine', 'frequency': 440, 'amplitude': '$level'}}, 'output': 'o'}");
    private static final SoundGraph PARENT = parse("{'inputs': {'drive': {'min': 0, 'max': 1, 'default': 0.25}}, 'nodes': {'c': {'graph': 'test:child', 'level': '$drive'}, 'd': {'graph': 'test:child', 'level': 0.75}, 'mix': {'type': 'empiric:add', 'a': 'c', 'b': 'd'}}, 'output': 'mix', 'lod': 'test:cheap', 'lod_distance': 32}");
    private static final Function<String, SoundGraph> RESOLVER = id -> id.equals("test:child") ? CHILD : null;

    private float[] render(SoundGraph graph) {
        SoundEngine engine = new SoundEngine();
        engine.play(SoundDefinition.compile(graph, registry, RESOLVER), 1, 0);
        return engine.renderOffline(4800);
    }

    @Test
    void embeddedSoundsSurviveARoundTrip() {
        SoundGraphDocument document = SoundGraphDocument.of(PARENT, registry, RESOLVER);
        SoundGraph written = document.toGraph();
        assertArrayEquals(render(PARENT), render(written));
        assertEquals("test:cheap", written.lod());
        assertEquals(32, written.lodDistance());
    }

    @Test
    void embedNodesExposeTheirInputsAndValues() {
        SoundGraphDocument document = SoundGraphDocument.of(PARENT, registry, RESOLVER);
        CircuitNode fixed = null;
        for (CircuitNode node : document.graph().nodes) {
            if (document.isEmbed(node) && node.text("name", "").equals("d")) {
                fixed = node;
            }
        }
        assertEquals(java.util.List.of("level"), document.embedInputNames(fixed));
        assertEquals(0.75, document.embedValue(fixed, "level"), 1e-9);
        document.setEmbedValue(fixed, "level", 0.1);
        assertEquals(0.1, document.toGraph().nodes().getObject("d").getDouble("level", 0), 1e-9);
    }

    @Test
    void snapshotsRestoreEveryEdit() {
        SoundGraphDocument document = SoundGraphDocument.of(CHILD, registry, RESOLVER);
        SoundGraphDocument.Snapshot before = document.snapshot();
        CircuitNode added = document.graph().add("empiric:saw", 10, 10);
        document.setTail(3);
        document.setLod("test:cheap");
        assertFalse(before.sameAs(document.snapshot()));
        document.restore(before);
        assertNull(document.graph().node(added.id));
        assertEquals(0, document.tail());
        assertEquals("", document.lod());
        assertTrue(before.sameAs(document.snapshot()));
    }

    @Test
    void historyStepsBothWaysAndDropsRedoOnANewEdit() {
        SoundEditHistory<String> history = new SoundEditHistory<>(2);
        history.record("a");
        history.record("b");
        history.record("c");
        assertEquals("c", history.undo("d"));
        assertEquals("b", history.undo("c"));
        assertNull(history.undo("b"));
        assertEquals("c", history.redo("b"));
        history.record("c");
        assertNull(history.redo("x"));
    }

    @Test
    void dependenciesFollowEmbedsLodsAndSamples() {
        SoundGraph sampled = parse("{'nodes': {'s': {'type': 'empiric:sample', 'sample': 'test:rec'}}, 'output': 's'}");
        Map<String, SoundGraph> graphs = Map.of("test:child", CHILD, "test:cheap", sampled);
        SoundGraphDocument.Dependencies found = SoundGraphDocument.dependencies(PARENT, graphs::get);
        assertEquals(Set.of("test:child", "test:cheap"), found.graphs());
        assertEquals(Set.of("test:rec"), found.samples());
    }
}
