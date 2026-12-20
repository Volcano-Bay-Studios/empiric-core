package xyz.volcanobay.empiric.core.network;

import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class RegionGraphTest {

    private static final boolean LONG = "long".equals(System.getProperty("empiric.fuzz"));

    @Test
    void twoFullSectionsShareOneEdge() {
        RegionGraph graph = new RegionGraph(ConnectRule.ANY);
        graph.setSection(0, 0, 0, VoxelSection.full(1));
        graph.setSection(1, 0, 0, VoxelSection.full(1));
        graph.flush();
        assertEquals(2, graph.nodeCount());
        assertEquals(1, graph.edgeCount());
        assertEquals(1024, graph.edgeArea(0));
        assertEquals(1, graph.componentCount());
        assertEquals(2L * VoxelSection.OCTS, graph.componentOcts(graph.componentAt(0, 0, 0)));
    }

    @Test
    void fullSectionsOfClassesThatDontConnectStayApart() {
        RegionGraph graph = new RegionGraph(ConnectRule.SAME_CLASS);
        graph.setSection(0, 0, 0, VoxelSection.full(1));
        graph.setSection(0, 1, 0, VoxelSection.full(2));
        graph.flush();
        assertEquals(0, graph.edgeCount());
        assertEquals(2, graph.componentCount());
    }

    @Test
    void aWallSplitsASection() {
        TestWorld world = new TestWorld(1, 1, 1);
        world.fill(0, 0, 0, 31, 31, 31, 1);
        world.fill(16, 0, 0, 16, 31, 31, 0);
        RegionGraph graph = world.graph(ConnectRule.ANY);
        assertEquals(2, graph.componentCount());
        assertNotEquals(graph.componentAt(0, 0, 0), graph.componentAt(31, 0, 0));
        assertEquals(16L * 32 * 32, graph.componentOcts(graph.componentAt(0, 0, 0)));
    }

    @Test
    void aCutAcrossSectionsSplitsThem() {
        TestWorld world = new TestWorld(2, 1, 1);
        world.fill(0, 0, 0, 63, 31, 31, 1);
        for (int y = 0; y < 32; y++) {
            for (int z = 0; z < 32; z++) {
                world.cut(31, y, z, 0);
            }
        }
        RegionGraph graph = world.graph(ConnectRule.ANY);
        assertEquals(2, graph.componentCount());
    }

    @Test
    void editingInsideARoomKeepsItsId() {
        TestWorld world = openAirWithRoom();
        RegionGraph graph = world.graph(ConnectRule.ANY);
        int room = graph.componentAt(40, 40, 40);
        List<RegionGraph.Reshape> reshapes = listen(graph);
        world.fill(40, 40, 40, 40, 40, 40, 0);
        world.stage(graph, 1, 1, 1);
        graph.flush();
        assertEquals(room, graph.componentAt(41, 40, 40));
        assertEquals(1, reshapes.size());
        assertFalse(reshapes.getFirst().groups().stream().anyMatch(RegionGraph.Reshape.Group::created));
    }

    @Test
    void aSplitLeavesTheIdWithTheLargerSide() {
        TestWorld world = openAirWithRoom();
        RegionGraph graph = world.graph(ConnectRule.ANY);
        int room = graph.componentAt(40, 40, 40);
        List<RegionGraph.Reshape> reshapes = listen(graph);
        world.fill(42, 36, 36, 42, 59, 59, 0);
        world.stage(graph, 1, 1, 1);
        graph.flush();
        assertEquals(room, graph.componentAt(50, 40, 40));
        int small = graph.componentAt(40, 40, 40);
        assertNotEquals(room, small);
        RegionGraph.Reshape.Group created = reshapes.getFirst().groups().stream().filter(RegionGraph.Reshape.Group::created).findFirst().orElseThrow();
        assertEquals(small, created.component());
        assertEquals(room, created.sources()[0]);
    }

    @Test
    void aMergeLeavesTheIdWithTheLargerSide() {
        TestWorld world = openAirWithRoom();
        world.fill(42, 36, 36, 42, 59, 59, 0);
        RegionGraph graph = world.graph(ConnectRule.ANY);
        int big = graph.componentAt(50, 40, 40);
        int small = graph.componentAt(40, 40, 40);
        List<RegionGraph.Reshape> reshapes = listen(graph);
        world.fill(42, 36, 36, 42, 59, 59, 1);
        world.stage(graph, 1, 1, 1);
        graph.flush();
        assertEquals(big, graph.componentAt(40, 40, 40));
        assertTrue(contains(reshapes.getFirst().removed(), small));
    }

    @Test
    void wallingOffAPocketFromTheSkySplitsIt() {
        TestWorld world = new TestWorld(2, 2, 2);
        world.fill(0, 0, 0, 63, 63, 63, 1);
        RegionGraph graph = world.graph(ConnectRule.ANY);
        int sky = graph.componentAt(0, 63, 0);
        assertTrue(graph.componentSkyNodes(sky) > 0);
        world.fill(28, 28, 28, 36, 36, 36, 0);
        world.fill(29, 29, 29, 35, 35, 35, 1);
        for (int x = 0; x < 2; x++) {
            for (int y = 0; y < 2; y++) {
                for (int z = 0; z < 2; z++) {
                    world.stage(graph, x, y, z);
                }
            }
        }
        graph.flush();
        assertEquals(sky, graph.componentAt(0, 63, 0));
        int pocket = graph.componentAt(32, 32, 32);
        assertNotEquals(sky, pocket);
        assertEquals(0, graph.componentSkyNodes(pocket));
        assertEquals(7L * 7 * 7, graph.componentOcts(pocket));
    }

    @Test
    void placingABlockInOpenAirSplitsNothing() {
        TestWorld world = new TestWorld(2, 2, 2);
        world.fill(0, 0, 0, 63, 63, 63, 1);
        RegionGraph graph = world.graph(ConnectRule.ANY);
        int sky = graph.componentAt(0, 0, 0);
        world.fill(31, 31, 31, 32, 32, 32, 0);
        for (int x = 0; x < 2; x++) {
            for (int y = 0; y < 2; y++) {
                for (int z = 0; z < 2; z++) {
                    world.stage(graph, x, y, z);
                }
            }
        }
        graph.flush();
        assertEquals(1, graph.componentCount());
        assertEquals(sky, graph.componentAt(63, 63, 63));
    }

    @Test
    void unloadingANeighbourMarksTheFrontier() {
        TestWorld world = new TestWorld(2, 1, 1);
        world.fill(16, 8, 8, 47, 20, 20, 1);
        RegionGraph graph = world.graph(ConnectRule.ANY);
        int room = graph.componentAt(16, 8, 8);
        int before = graph.componentFrontierNodes(room);
        assertFalse(graph.nodeTouchesUnloaded(graph.nodeAt(31, 10, 10)));
        world.loaded[world.sectionIndex(1, 0, 0)] = false;
        world.stage(graph, 1, 0, 0);
        graph.flush();
        assertTrue(graph.nodeTouchesUnloaded(graph.nodeAt(31, 10, 10)));
        assertEquals(16L * 13 * 13, graph.componentOcts(room));
        world.loaded[world.sectionIndex(1, 0, 0)] = true;
        world.stage(graph, 1, 0, 0);
        graph.flush();
        assertFalse(graph.nodeTouchesUnloaded(graph.nodeAt(31, 10, 10)));
        assertEquals(before, graph.componentFrontierNodes(room));
        assertEquals(room, graph.componentAt(47, 20, 20));
    }

    @Test
    void matchesBruteForceFlood() {
        int runs = LONG ? 400 : 40;
        for (int seed = 1; seed <= runs; seed++) {
            Random random = new Random(seed);
            int size = LONG && random.nextBoolean() ? 3 : 2;
            TestWorld world = TestWorld.random(random, size);
            ConnectRule rule = random.nextBoolean() ? ConnectRule.ANY : ConnectRule.SAME_CLASS;
            check(world, world.graph(rule), rule, "seed " + seed);
        }
    }

    @Test
    void boundaryFacesMatchBruteForce() {
        for (int seed = 1; seed <= 12; seed++) {
            Random random = new Random(seed * 31L);
            TestWorld world = TestWorld.random(random, 2);
            ConnectRule rule = random.nextBoolean() ? ConnectRule.ANY : ConnectRule.SAME_CLASS;
            RegionGraph graph = world.graph(rule);
            Long2IntOpenHashMap expected = new Long2IntOpenHashMap();
            for (int i = 0; i < world.classes.length; i++) {
                int x = world.x(i);
                int y = world.y(i);
                int z = world.z(i);
                int component = graph.componentAt(x, y, z);
                if (component < 0) {
                    continue;
                }
                for (int direction = 0; direction < 6; direction++) {
                    int step = (direction & 1) == 1 ? 1 : -1;
                    int axis = direction >> 1;
                    long nx = x + (axis == 0 ? step : 0);
                    long ny = y + (axis == 1 ? step : 0);
                    long nz = z + (axis == 2 ? step : 0);
                    if (graph.componentAt(nx, ny, nz) != component) {
                        expected.addTo(face(component, nx, ny, nz, direction), 1);
                    }
                }
            }
            Long2IntOpenHashMap actual = new Long2IntOpenHashMap();
            graph.forEachComponent(component -> graph.forEachBoundary(component, (x, y, z, direction) -> actual.addTo(face(component, x, y, z, direction), 1)));
            assertEquals(expected, actual, "seed " + seed);
        }
    }

    private static long face(int component, long x, long y, long z, int direction) {
        return ((((long) component * 128 + x + 1) * 128 + y + 1) * 128 + z + 1) * 8 + direction;
    }

    @Test
    void editsMatchBruteForceFlood() {
        int runs = LONG ? 150 : 15;
        int steps = LONG ? 40 : 15;
        for (int seed = 1; seed <= runs; seed++) {
            Random random = new Random(seed * 7919L);
            TestWorld world = TestWorld.random(random, 2);
            ConnectRule rule = random.nextBoolean() ? ConnectRule.ANY : ConnectRule.SAME_CLASS;
            RegionGraph graph = world.graph(rule);
            List<RegionGraph.Reshape> reshapes = listen(graph);
            for (int step = 0; step < steps; step++) {
                String label = "seed " + seed + " step " + step;
                int[] before = ids(world, graph);
                IntOpenHashSet aliveBefore = alive(graph);
                int edits = 1 + random.nextInt(3);
                for (int i = 0; i < edits; i++) {
                    edit(world, graph, random);
                }
                reshapes.clear();
                graph.flush();
                check(world, graph, rule, label);
                checkReshapes(world, graph, before, aliveBefore, reshapes, label);
            }
        }
    }

    private static void edit(TestWorld world, RegionGraph graph, Random random) {
        int kind = random.nextInt(10);
        if (kind < 6) {
            world.stageBox(graph, world.randomBox(random, 3));
        } else if (kind < 8) {
            int x = random.nextInt(world.sizeX);
            int y = random.nextInt(world.sizeY);
            int z = random.nextInt(world.sizeZ);
            world.cuts[random.nextInt(3)][world.index(x, y, z)] ^= true;
            world.stage(graph, x >> 5, y >> 5, z >> 5);
        } else {
            int sectionX = random.nextInt(world.sectionsX);
            int sectionY = random.nextInt(world.sectionsY);
            int sectionZ = random.nextInt(world.sectionsZ);
            int index = world.sectionIndex(sectionX, sectionY, sectionZ);
            world.loaded[index] = !world.loaded[index];
            world.stage(graph, sectionX, sectionY, sectionZ);
        }
    }

    private static int[] ids(TestWorld world, RegionGraph graph) {
        int[] ids = new int[world.classes.length];
        for (int i = 0; i < ids.length; i++) {
            ids[i] = graph.componentAt(world.x(i), world.y(i), world.z(i));
        }
        return ids;
    }

    private static IntOpenHashSet alive(RegionGraph graph) {
        IntOpenHashSet alive = new IntOpenHashSet();
        graph.forEachComponent(alive::add);
        return alive;
    }

    private static void checkReshapes(TestWorld world, RegionGraph graph, int[] before, IntOpenHashSet aliveBefore, List<RegionGraph.Reshape> reshapes, String label) {
        IntOpenHashSet alive = new IntOpenHashSet(aliveBefore);
        IntOpenHashSet regrouped = new IntOpenHashSet();
        IntOpenHashSet created = new IntOpenHashSet();
        for (RegionGraph.Reshape reshape : reshapes) {
            IntOpenHashSet seen = new IntOpenHashSet();
            for (RegionGraph.Reshape.Group group : reshape.groups()) {
                assertTrue(seen.add(group.component()), label + ": two groups share id " + group.component());
                for (int source : group.sources()) {
                    assertTrue(alive.contains(source), label + ": source " + source + " wasn't alive");
                }
                if (group.created()) {
                    assertFalse(alive.contains(group.component()), label + ": created id " + group.component() + " was already alive");
                    created.add(group.component());
                } else {
                    assertTrue(alive.contains(group.component()), label + ": kept id " + group.component() + " wasn't alive");
                    assertTrue(contains(group.sources(), group.component()), label + ": kept id " + group.component() + " isn't one of its sources");
                }
                regrouped.add(group.component());
            }
            for (RegionGraph.Reshape.Group group : reshape.groups()) {
                alive.add(group.component());
            }
            for (int removed : reshape.removed()) {
                assertTrue(alive.remove(removed), label + ": removed id " + removed + " wasn't alive");
                assertFalse(seen.contains(removed), label + ": id " + removed + " was both kept and removed");
            }
        }
        assertEquals(alive, alive(graph), label + ": live components don't match the reshapes");
        Int2LongOpenHashMap octsBefore = new Int2LongOpenHashMap();
        Int2LongOpenHashMap octsAfter = new Int2LongOpenHashMap();
        IntOpenHashSet keptAnOct = new IntOpenHashSet();
        for (int i = 0; i < before.length; i++) {
            int now = graph.componentAt(world.x(i), world.y(i), world.z(i));
            if (before[i] >= 0) {
                octsBefore.addTo(before[i], 1);
            }
            if (now >= 0) {
                octsAfter.addTo(now, 1);
                if (before[i] == now) {
                    keptAnOct.add(now);
                }
            }
        }
        for (int component : alive) {
            if (!regrouped.contains(component)) {
                assertEquals(octsBefore.get(component), octsAfter.get(component), label + ": untouched component " + component + " changed size");
                assertEquals(octsAfter.get(component), keptAnOct.contains(component) ? octsAfter.get(component) : 0, label + ": untouched component " + component + " moved");
            } else if (!created.contains(component)) {
                assertTrue(keptAnOct.contains(component), label + ": component " + component + " kept its id but holds none of its old octs");
            }
        }
    }

    private static void check(TestWorld world, RegionGraph graph, ConnectRule rule, String label) {
        int[] brute = world.flood(rule);
        Int2IntOpenHashMap graphToBrute = new Int2IntOpenHashMap();
        Int2IntOpenHashMap bruteToGraph = new Int2IntOpenHashMap();
        int bruteCount = 0;
        long[] bruteSizes = new long[brute.length + 1];
        boolean[] bruteSky = new boolean[brute.length + 1];
        boolean[] bruteFrontier = new boolean[brute.length + 1];
        long linkedAcrossNodes = 0;
        for (int i = 0; i < brute.length; i++) {
            int x = world.x(i);
            int y = world.y(i);
            int z = world.z(i);
            int component = graph.componentAt(x, y, z);
            if (brute[i] < 0) {
                assertEquals(-1, component, label + ": non-member " + x + " " + y + " " + z + " is in the graph");
                continue;
            }
            assertTrue(component >= 0, label + ": member " + x + " " + y + " " + z + " is missing");
            bruteCount = Math.max(bruteCount, brute[i] + 1);
            bruteSizes[brute[i]]++;
            bruteSky[brute[i]] |= world.underSky(i);
            bruteFrontier[brute[i]] |= world.onFrontier(i);
            int mapped = graphToBrute.getOrDefault(component, -1);
            if (mapped == -1) {
                graphToBrute.put(component, brute[i]);
            } else {
                assertEquals(mapped, brute[i], label + ": graph component " + component + " covers two brute components");
            }
            int back = bruteToGraph.getOrDefault(brute[i], -1);
            if (back == -1) {
                bruteToGraph.put(brute[i], component);
            } else {
                assertEquals(back, component, label + ": brute component " + brute[i] + " is split in the graph");
            }
            for (int axis = 0; axis < 3; axis++) {
                int neighbour = world.neighbour(i, axis);
                if (neighbour >= 0 && world.linked(i, neighbour, axis, rule) && graph.nodeAt(x, y, z) != graph.nodeAt(world.x(neighbour), world.y(neighbour), world.z(neighbour))) {
                    linkedAcrossNodes++;
                }
            }
        }
        assertEquals(bruteCount, graph.componentCount(), label + ": component count");
        graph.forEachComponent(component -> {
            int bruteLabel = graphToBrute.get(component);
            assertEquals(bruteSizes[bruteLabel], graph.componentOcts(component), label + ": size of component " + component);
            assertEquals(bruteSky[bruteLabel], graph.componentSkyNodes(component) > 0, label + ": sky of component " + component);
            assertEquals(bruteFrontier[bruteLabel], graph.componentFrontierNodes(component) > 0, label + ": frontier of component " + component);
        });
        long area = 0;
        for (int edge = 0; edge < graph.edgeCapacity(); edge++) {
            if (graph.isEdge(edge)) {
                area += graph.edgeArea(edge);
            }
        }
        assertEquals(linkedAcrossNodes, area, label + ": edge areas");
    }

    /**
     * Open air over two sections a side, with a closed room of 23³ octs inside section (1, 1, 1).
     */
    private static TestWorld openAirWithRoom() {
        TestWorld world = new TestWorld(2, 2, 2);
        world.fill(0, 0, 0, 63, 63, 63, 1);
        world.fill(34, 34, 34, 61, 61, 61, 0);
        world.fill(36, 36, 36, 59, 59, 59, 1);
        return world;
    }

    private static List<RegionGraph.Reshape> listen(RegionGraph graph) {
        List<RegionGraph.Reshape> reshapes = new ArrayList<>();
        graph.setListener(reshapes::add);
        return reshapes;
    }

    private static boolean contains(int[] values, int value) {
        for (int candidate : values) {
            if (candidate == value) {
                return true;
            }
        }
        return false;
    }
}
