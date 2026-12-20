package xyz.volcanobay.empiric.core.entry;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.data.tree.DataNode;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class DataInheritanceTest {

    private static DataNode object(Object... keysAndValues) {
        DataNode node = DataNode.object();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            Object value = keysAndValues[i + 1];
            DataNode child = value instanceof DataNode given ? given : value instanceof String text ? DataNode.of(text) : value instanceof Boolean flag ? DataNode.of(flag) : DataNode.of(((Number) value).longValue());
            node.put((String) keysAndValues[i], child);
        }
        return node;
    }

    @Test
    void childOverridesAndMergesObjects() {
        Map<String, DataNode> files = new LinkedHashMap<>();
        files.put("a:base", object("abstract", true, "modules", object("heat", object("capacity", 100, "max", 5), "fuel", object())));
        files.put("a:child", object("parent", "base", "modules", object("heat", object("capacity", 400), "fuel", DataNode.NULL)));
        DataInheritance.Result result = DataInheritance.resolve(files);
        assertTrue(result.errors().isEmpty());
        DataNode child = result.nodes().get("a:child");
        assertNull(child.get("parent"));
        assertNull(child.get("abstract"));
        DataNode heat = child.get("modules").get("heat");
        assertEquals(400, heat.get("capacity").asNumber().intValue());
        assertEquals(5, heat.get("max").asNumber().intValue());
        assertNull(child.get("modules").get("fuel"));
        assertTrue(DataInheritance.isAbstract(result.nodes().get("a:base")));
    }

    @Test
    void listsWithIdsMergeById() {
        DataNode base = DataNode.array();
        base.add(object("id", "mag", "x", 1, "y", 2));
        base.add(object("id", "rail", "x", 3));
        base.add(object("id", "grip", "x", 4));
        DataNode top = DataNode.array();
        top.add(object("id", "mag", "x", 9));
        top.add(object("id", "rail", "remove", true));
        top.add(object("id", "scope", "x", 5));
        Map<String, DataNode> files = new LinkedHashMap<>();
        files.put("a:gun", object("sockets", base, "tags", DataNode.array(List.of(DataNode.of("a")))));
        files.put("a:rifle", object("parent", "gun", "sockets", top, "tags", DataNode.array(List.of(DataNode.of("b")))));
        DataNode rifle = DataInheritance.resolve(files).nodes().get("a:rifle");
        List<DataNode> sockets = rifle.get("sockets").elements();
        assertEquals(3, sockets.size());
        assertEquals("mag", sockets.get(0).get("id").asString());
        assertEquals(9, sockets.get(0).get("x").asNumber().intValue());
        assertEquals(2, sockets.get(0).get("y").asNumber().intValue());
        assertEquals("grip", sockets.get(1).get("id").asString());
        assertEquals("scope", sockets.get(2).get("id").asString());
        assertEquals(List.of("b"), rifle.getStrings("tags"));
    }

    @Test
    void parentsMergeInOrder() {
        Map<String, DataNode> files = new LinkedHashMap<>();
        files.put("a:one", object("x", 1, "y", 1));
        files.put("a:two", object("y", 2));
        DataNode child = DataNode.object();
        DataNode parents = DataNode.array();
        parents.add(DataNode.of("one"));
        parents.add(DataNode.of("a:two"));
        child.put("parent", parents);
        files.put("a:child", child);
        DataNode resolved = DataInheritance.resolve(files).nodes().get("a:child");
        assertEquals(1, resolved.get("x").asNumber().intValue());
        assertEquals(2, resolved.get("y").asNumber().intValue());
    }

    @Test
    void cyclesAndMissingParentsFail() {
        Map<String, DataNode> files = new LinkedHashMap<>();
        files.put("a:x", object("parent", "y"));
        files.put("a:y", object("parent", "x"));
        files.put("a:z", object("parent", "missing"));
        files.put("a:ok", object("v", 1));
        DataInheritance.Result result = DataInheritance.resolve(files);
        assertTrue(result.errors().containsKey("a:x"));
        assertTrue(result.errors().containsKey("a:y"));
        assertTrue(result.errors().containsKey("a:z"));
        assertTrue(result.nodes().containsKey("a:ok"));
    }

    @Test
    void treePathsReadAndWrite() {
        DataNode root = object("modules", object("heat", object("capacity", 1)));
        DataNode written = DataNode.with(root, List.of("modules", "heat", "capacity"), DataNode.of(5L));
        assertEquals(5, DataNode.at(written, List.of("modules", "heat", "capacity")).asNumber().intValue());
        assertEquals(1, DataNode.at(root, List.of("modules", "heat", "capacity")).asNumber().intValue());
        DataNode created = DataNode.with(DataNode.object(), List.of("a", "b"), DataNode.of("c"));
        assertEquals("c", DataNode.at(created, List.of("a", "b")).asString());
        DataNode removed = DataNode.with(written, List.of("modules", "heat"), null);
        assertNull(DataNode.at(removed, List.of("modules", "heat")));
    }
}
