package xyz.volcanobay.empiric.core.network;

import it.unimi.dsi.fastutil.ints.*;
import it.unimi.dsi.fastutil.longs.*;
import it.unimi.dsi.fastutil.shorts.ShortArrayList;
import xyz.volcanobay.empiric.core.spatial.OctreeMasks;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * The members of one network type in one space, as a graph of regions. A node is a group of members that connect
 * inside one 32³-oct section. A mixed section keeps its members as fragments, the connected pockets of each 4³-oct
 * cell, and a node is the fragments that connect inside the section. A section whose octs are all members of one class
 * is one node with no fragments. An edge joins two nodes of neighbouring sections that touch, and carries the number of
 * oct faces they share. A component is a connected group of nodes, which is one network.
 *
 * <p>Sections are staged with {@link #setSection} and {@link #removeSection}, and {@link #flush()} applies them. Changed
 * sections next to each other are applied together, and the components they touch are repaired exactly. A split is found
 * by searching from every side of the change at once until at most one search is still running, so it costs the size of
 * the smaller sides. When components split or merge, the side holding most of a component's octs keeps its id, and a
 * replaced section's new nodes inherit the components of the old nodes they overlap. Each applied group of sections is
 * reported to the {@link Listener} as one {@link Reshape}.
 *
 * <p>A node touches the sky when it has members on the top face of the highest section, and touches unloaded space when
 * it has members on a face whose neighbouring section isn't in the graph. Below the lowest section counts as closed.
 * Components count such nodes. Queries see the state after the last flush. Not thread-safe.
 */
public final class RegionGraph {

    /**
     * The cell given for the members of a node that covers its whole section.
     */
    public static final int WHOLE = -1;

    private static final int SKY = 1;
    private static final int FRONTIER = 2;
    private static final int[] FACE_BITS = faceBits();
    private static final int[] SHIFTS = {1, 16, 4};
    private static final Object UNLOAD = new Object();

    private final ConnectRule rule;
    private final int minSectionY;
    private final int maxSectionY;
    private final Long2ObjectOpenHashMap<Placed> sections = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<Object> pending = new Long2ObjectOpenHashMap<>();
    private Listener listener = reshape -> {
    };

    private int nodeCapacity;
    private int liveNodes;
    private long[] nodeSection = new long[64];
    private int[] nodeLocal = new int[64];
    private int[] nodeOcts = new int[64];
    private int[] nodeComponent = new int[64];
    private int[] nodeSlot = new int[64];
    private byte[] nodeFlags = new byte[64];
    private int[] visitStamp = new int[64];
    private int[] visitFlood = new int[64];
    private IntArrayList[] nodeEdges = new IntArrayList[64];
    private final IntArrayList freeNodes = new IntArrayList();

    private int edgeCapacity;
    private int liveEdges;
    private int[] edgeA = new int[64];
    private int[] edgeB = new int[64];
    private int[] edgeArea = new int[64];
    private final IntArrayList freeEdges = new IntArrayList();

    private int componentCapacity;
    private int liveComponents;
    private IntArrayList[] componentNodes = new IntArrayList[16];
    private long[] componentOcts = new long[16];
    private int[] componentSky = new int[16];
    private int[] componentFrontier = new int[16];
    private final IntArrayList freeComponents = new IntArrayList();

    private int stamp;

    /**
     * A graph with no sky and no floor. Missing sections on every side count as unloaded.
     */
    public RegionGraph(ConnectRule rule) {
        this(rule, Integer.MIN_VALUE, Integer.MAX_VALUE);
    }

    /**
     * A graph whose sections run from {@code minSectionY} to {@code maxSectionY}. Above the highest is sky.
     */
    public RegionGraph(ConnectRule rule, int minSectionY, int maxSectionY) {
        this.rule = rule;
        this.minSectionY = minSectionY;
        this.maxSectionY = maxSectionY;
    }

    public ConnectRule rule() {
        return rule;
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    /**
     * Stages a section to add or replace on the next {@link #flush()}.
     */
    public void setSection(int sectionX, int sectionY, int sectionZ, VoxelSection section) {
        pending.put(SectionKeys.pack(sectionX, sectionY, sectionZ), section);
    }

    /**
     * Stages a section whose layout was worked out ahead, as by {@link #layout} on another thread.
     */
    public void setSection(int sectionX, int sectionY, int sectionZ, Layout layout) {
        if (layout.rule != rule) {
            throw new IllegalArgumentException("the layout was made for another rule");
        }
        pending.put(SectionKeys.pack(sectionX, sectionY, sectionZ), layout);
    }

    /**
     * Stages a section to drop on the next {@link #flush()}, as when its chunk unloads.
     */
    public void removeSection(int sectionX, int sectionY, int sectionZ) {
        pending.put(SectionKeys.pack(sectionX, sectionY, sectionZ), UNLOAD);
    }

    public boolean hasPending() {
        return !pending.isEmpty();
    }

    /**
     * Applies every staged section and repairs the components.
     */
    public void flush() {
        if (pending.isEmpty()) {
            return;
        }
        LongOpenHashSet left = new LongOpenHashSet(pending.keySet());
        while (!left.isEmpty()) {
            long start = left.iterator().nextLong();
            LongArrayList cluster = new LongArrayList();
            left.remove(start);
            cluster.add(start);
            for (int i = 0; i < cluster.size(); i++) {
                for (int direction = 0; direction < 6; direction++) {
                    long neighbour = SectionKeys.offset(cluster.getLong(i), direction);
                    if (left.remove(neighbour)) {
                        cluster.add(neighbour);
                    }
                }
            }
            apply(cluster);
        }
        pending.clear();
    }

    public boolean hasSection(int sectionX, int sectionY, int sectionZ) {
        return sections.containsKey(SectionKeys.pack(sectionX, sectionY, sectionZ));
    }

    public VoxelSection section(int sectionX, int sectionY, int sectionZ) {
        Placed placed = sections.get(SectionKeys.pack(sectionX, sectionY, sectionZ));
        return placed == null ? null : placed.section;
    }

    /**
     * Visits every node of a section, if the section is in the graph.
     */
    public void forEachNode(int sectionX, int sectionY, int sectionZ, IntConsumer action) {
        Placed placed = sections.get(SectionKeys.pack(sectionX, sectionY, sectionZ));
        if (placed == null) {
            return;
        }
        for (int node : placed.nodes) {
            action.accept(node);
        }
    }

    /**
     * Visits every face between a member of the component and an oct outside it, with the outside oct and the
     * {@link OctreeMasks} direction from the member to it. Faces inside a cell come from mask shifts, and only faces that
     * cross a cell look up their neighbour.
     */
    public void forEachBoundary(int component, BoundaryVisitor visitor) {
        IntList nodes = componentNodes(component);
        for (int i = 0; i < nodes.size(); i++) {
            int node = nodes.getInt(i);
            long key = nodeSection[node];
            Placed placed = sections.get(key);
            long baseX = (long) SectionKeys.x(key) * 32;
            long baseY = (long) SectionKeys.y(key) * 32;
            long baseZ = (long) SectionKeys.z(key) * 32;
            if (placed.cellStart == null) {
                for (int direction = 0; direction < 6; direction++) {
                    for (int u = 0; u < 32; u++) {
                        for (int v = 0; v < 32; v++) {
                            long x = baseX + sideCoordinate(direction, 0, u, v);
                            long y = baseY + sideCoordinate(direction, 1, u, v);
                            long z = baseZ + sideCoordinate(direction, 2, u, v);
                            outside(component, x, y, z, direction, visitor);
                        }
                    }
                }
                continue;
            }
            int local = nodeLocal[node];
            for (int f = placed.nodeFragStart[local]; f < placed.nodeFragStart[local + 1]; f++) {
                int fragment = placed.nodeFrags[f];
                int cell = placed.fragCell[fragment];
                long mask = placed.fragMask[fragment];
                long cellX = baseX + (cell & 7) * 4L;
                long cellY = baseY + (cell >> 6) * 4L;
                long cellZ = baseZ + (cell >> 3 & 7) * 4L;
                long inside = cellMembers(placed, cell, component);
                for (int direction = 0; direction < 6; direction++) {
                    int shift = SHIFTS[direction >> 1];
                    long edge = OctreeMasks.face(direction);
                    long inner = (direction & 1) == 1 ? mask & ~edge & ~(inside >>> shift) : mask & ~edge & ~(inside << shift);
                    long crossing = mask & edge;
                    int stepX = direction == OctreeMasks.PX ? 1 : direction == OctreeMasks.NX ? -1 : 0;
                    int stepY = direction == OctreeMasks.PY ? 1 : direction == OctreeMasks.NY ? -1 : 0;
                    int stepZ = direction == OctreeMasks.PZ ? 1 : direction == OctreeMasks.NZ ? -1 : 0;
                    while (inner != 0) {
                        int bit = Long.numberOfTrailingZeros(inner);
                        inner &= inner - 1;
                        visitor.visit(cellX + (bit & 3) + stepX, cellY + (bit >> 4) + stepY, cellZ + (bit >> 2 & 3) + stepZ, direction);
                    }
                    while (crossing != 0) {
                        int bit = Long.numberOfTrailingZeros(crossing);
                        crossing &= crossing - 1;
                        outside(component, cellX + (bit & 3) + stepX, cellY + (bit >> 4) + stepY, cellZ + (bit >> 2 & 3) + stepZ, direction, visitor);
                    }
                }
            }
        }
    }

    /**
     * The octs of a cell that belong to the component, across all its fragments there.
     */
    private long cellMembers(Placed placed, int cell, int component) {
        long members = 0;
        for (int i = placed.start(cell); i < placed.end(cell); i++) {
            if (nodeComponent[placed.node(i)] == component) {
                members |= placed.mask(i);
            }
        }
        return members;
    }

    private void outside(int component, long x, long y, long z, int direction, BoundaryVisitor visitor) {
        if (componentAt(x, y, z) != component) {
            visitor.visit(x, y, z, direction);
        }
    }

    /**
     * One coordinate of the oct just outside a section, on its side facing {@code direction} at {@code (u, v)}.
     */
    private static int sideCoordinate(int direction, int axis, int u, int v) {
        int sideAxis = direction >> 1;
        if (axis == sideAxis) {
            return (direction & 1) == 1 ? 32 : -1;
        }
        int first = sideAxis == 0 ? 1 : 0;
        return axis == first ? u : v;
    }

    /**
     * The node holding the oct, or -1 when it isn't a member or its section isn't in the graph.
     */
    public int nodeAt(long x, long y, long z) {
        Placed placed = sections.get(SectionKeys.of(x, y, z));
        if (placed == null || placed.nodes.length == 0) {
            return -1;
        }
        if (placed.cellStart == null) {
            return placed.nodes[0];
        }
        int localX = (int) Math.floorMod(x, 32L);
        int localY = (int) Math.floorMod(y, 32L);
        int localZ = (int) Math.floorMod(z, 32L);
        int cell = VoxelSection.cell(localX >> 2, localY >> 2, localZ >> 2);
        long bit = OctreeMasks.bit(localX & 3, localY & 3, localZ & 3);
        for (int i = placed.start(cell); i < placed.end(cell); i++) {
            if ((placed.mask(i) & bit) != 0) {
                return placed.node(i);
            }
        }
        return -1;
    }

    /**
     * Visits the fragments of one 4³-oct cell, given in cells, with each fragment's node and member mask. A cell of a full
     * section is one fragment with every bit set. Visits nothing when the cell's section isn't in the graph.
     */
    public void forEachCellFragment(long cellX, long cellY, long cellZ, CellFragmentVisitor visitor) {
        Placed placed = sections.get(SectionKeys.pack((int) Math.floorDiv(cellX, 8L), (int) Math.floorDiv(cellY, 8L), (int) Math.floorDiv(cellZ, 8L)));
        if (placed == null || placed.nodes.length == 0) {
            return;
        }
        if (placed.cellStart == null) {
            visitor.visit(placed.nodes[0], OctreeMasks.ALL);
            return;
        }
        int cell = VoxelSection.cell((int) Math.floorMod(cellX, 8L), (int) Math.floorMod(cellY, 8L), (int) Math.floorMod(cellZ, 8L));
        for (int i = placed.start(cell); i < placed.end(cell); i++) {
            visitor.visit(placed.node(i), placed.mask(i));
        }
    }

    /**
     * The component holding the oct, or -1.
     */
    public int componentAt(long x, long y, long z) {
        int node = nodeAt(x, y, z);
        return node < 0 ? -1 : nodeComponent[node];
    }

    public int nodeCount() {
        return liveNodes;
    }

    /**
     * One past the highest node id, for iterating with {@link #isNode}.
     */
    public int nodeCapacity() {
        return nodeCapacity;
    }

    public boolean isNode(int node) {
        return node >= 0 && node < nodeCapacity && nodeEdges[node] != null;
    }

    public int edgeCount() {
        return liveEdges;
    }

    /**
     * One past the highest edge id, for iterating with {@link #isEdge}.
     */
    public int edgeCapacity() {
        return edgeCapacity;
    }

    public boolean isEdge(int edge) {
        return edge >= 0 && edge < edgeCapacity && edgeA[edge] >= 0;
    }

    public int componentCount() {
        return liveComponents;
    }

    public boolean isComponent(int component) {
        return component >= 0 && component < componentCapacity && componentNodes[component] != null;
    }

    public void forEachComponent(IntConsumer action) {
        for (int component = 0; component < componentCapacity; component++) {
            if (componentNodes[component] != null) {
                action.accept(component);
            }
        }
    }

    /**
     * The nodes of a component, in no particular order. The list is a live view and must not be held across a flush.
     */
    public IntList componentNodes(int component) {
        return IntLists.unmodifiable(componentNodes[component]);
    }

    public long componentOcts(int component) {
        return componentOcts[component];
    }

    /**
     * How many nodes of a component touch the sky.
     */
    public int componentSkyNodes(int component) {
        return componentSky[component];
    }

    /**
     * How many nodes of a component touch a section that isn't in the graph.
     */
    public int componentFrontierNodes(int component) {
        return componentFrontier[component];
    }

    public long nodeSection(int node) {
        return nodeSection[node];
    }

    /**
     * Whether a node covers its whole section, so it has no fragments.
     */
    public boolean nodeIsWhole(int node) {
        return sections.get(nodeSection[node]).cellStart == null;
    }

    /**
     * Visits the fragments of a node, each a cell and the mask of the node's members in it. A whole-section node is
     * visited once, with {@link #WHOLE} and every bit set.
     */
    public void forEachFragment(int node, FragmentVisitor visitor) {
        Placed placed = sections.get(nodeSection[node]);
        if (placed.cellStart == null) {
            visitor.visit(WHOLE, OctreeMasks.ALL);
            return;
        }
        int local = nodeLocal[node];
        for (int f = placed.nodeFragStart[local]; f < placed.nodeFragStart[local + 1]; f++) {
            int fragment = placed.nodeFrags[f];
            visitor.visit(placed.fragCell[fragment], placed.fragMask[fragment]);
        }
    }

    /**
     * How many fragments a node has, 1 for a whole-section node.
     */
    public int fragmentCount(int node) {
        Placed placed = sections.get(nodeSection[node]);
        int local = nodeLocal[node];
        return placed.cellStart == null ? 1 : placed.nodeFragStart[local + 1] - placed.nodeFragStart[local];
    }

    public int nodeOcts(int node) {
        return nodeOcts[node];
    }

    public int nodeComponent(int node) {
        return nodeComponent[node];
    }

    public boolean nodeTouchesSky(int node) {
        return (nodeFlags[node] & SKY) != 0;
    }

    public boolean nodeTouchesUnloaded(int node) {
        return (nodeFlags[node] & FRONTIER) != 0;
    }

    public int degree(int node) {
        return nodeEdges[node].size();
    }

    public int edge(int node, int index) {
        return nodeEdges[node].getInt(index);
    }

    public int edgeA(int edge) {
        return edgeA[edge];
    }

    public int edgeB(int edge) {
        return edgeB[edge];
    }

    /**
     * The number of oct faces the two nodes of an edge share.
     */
    public int edgeArea(int edge) {
        return edgeArea[edge];
    }

    public int other(int edge, int node) {
        return edgeA[edge] == node ? edgeB[edge] : edgeA[edge];
    }

    /**
     * A rough count of the bytes held by the graph and its sections.
     */
    public long memoryBytes() {
        long bytes = nodeSection.length * (8L + 4 + 4 + 4 + 4 + 1 + 4 + 4 + 8) + edgeA.length * 12L + componentOcts.length * 24L;
        for (int node = 0; node < nodeCapacity; node++) {
            if (nodeEdges[node] != null) {
                bytes += 16 + nodeEdges[node].elements().length * 4L;
            }
        }
        for (int component = 0; component < componentCapacity; component++) {
            if (componentNodes[component] != null) {
                bytes += 16 + componentNodes[component].elements().length * 4L;
            }
        }
        for (Placed placed : sections.values()) {
            bytes += 64 + placed.nodes.length * 4L + placed.section.memoryBytes();
            if (placed.cellStart != null) {
                bytes += placed.cellStart.length * 4L + placed.fragMask.length * 14L + placed.nodeFrags.length * 4L + placed.nodeFragStart.length * 4L;
            }
        }
        return bytes;
    }

    private void apply(LongArrayList keys) {
        LongOpenHashSet keySet = new LongOpenHashSet(keys);
        IntOpenHashSet candidates = new IntOpenHashSet();
        IntOpenHashSet touched = new IntOpenHashSet();
        IntArrayList endpoints = new IntArrayList();
        Long2ObjectOpenHashMap<Old> olds = new Long2ObjectOpenHashMap<>();
        for (int i = 0; i < keys.size(); i++) {
            long key = keys.getLong(i);
            Placed old = sections.remove(key);
            if (old != null) {
                olds.put(key, snapshot(old));
                removeNodes(old, candidates, endpoints);
            }
        }
        IntArrayList newNodes = new IntArrayList();
        LongArrayList placedKeys = new LongArrayList();
        for (int i = 0; i < keys.size(); i++) {
            long key = keys.getLong(i);
            Object value = pending.get(key);
            if (value != UNLOAD) {
                Placed placed = place(key, value instanceof Layout layout ? layout : layout((VoxelSection) value, rule));
                sections.put(key, placed);
                placedKeys.add(key);
                newNodes.addAll(IntArrayList.wrap(placed.nodes));
            }
        }
        Long2IntOpenHashMap areas = new Long2IntOpenHashMap();
        for (int i = 0; i < placedKeys.size(); i++) {
            long key = placedKeys.getLong(i);
            Placed placed = sections.get(key);
            for (int direction = 0; direction < 6; direction++) {
                long neighbourKey = SectionKeys.offset(key, direction);
                Placed neighbour = sections.get(neighbourKey);
                if (neighbour != null && (!keySet.contains(neighbourKey) || (direction & 1) == 1)) {
                    linkSections(placed, neighbour, direction, areas);
                }
            }
        }
        addEdges(areas, candidates);
        Inheritance inherited = new Inheritance();
        for (int i = 0; i < placedKeys.size(); i++) {
            long key = placedKeys.getLong(i);
            Old old = olds.get(key);
            if (old != null) {
                inherit(sections.get(key), old, inherited);
            }
        }
        for (int i = 0; i < newNodes.size(); i++) {
            int node = newNodes.getInt(i);
            nodeFlags[node] = (byte) flags(node);
        }
        for (int i = 0; i < keys.size(); i++) {
            long key = keys.getLong(i);
            for (int direction = 0; direction < 6; direction++) {
                long neighbourKey = SectionKeys.offset(key, direction);
                if (!keySet.contains(neighbourKey)) {
                    refreshFlags(sections.get(neighbourKey), OctreeMasks.opposite(direction), touched);
                }
            }
        }
        Floods floods = flood(seeds(newNodes, endpoints));
        finish(floods, newNodes, inherited, candidates, touched);
    }

    private IntArrayList seeds(IntArrayList newNodes, IntArrayList endpoints) {
        IntArrayList seeds = new IntArrayList();
        int groupStamp = ++stamp;
        IntArrayFIFOQueue queue = new IntArrayFIFOQueue();
        for (int i = 0; i < newNodes.size(); i++) {
            int start = newNodes.getInt(i);
            if (visitStamp[start] == groupStamp) {
                continue;
            }
            visitStamp[start] = groupStamp;
            seeds.add(start);
            queue.enqueue(start);
            while (!queue.isEmpty()) {
                int node = queue.dequeueInt();
                IntArrayList edges = nodeEdges[node];
                for (int j = 0; j < edges.size(); j++) {
                    int other = other(edges.getInt(j), node);
                    if (nodeComponent[other] == -1 && visitStamp[other] != groupStamp) {
                        visitStamp[other] = groupStamp;
                        queue.enqueue(other);
                    }
                }
            }
        }
        for (int i = 0; i < endpoints.size(); i++) {
            int node = endpoints.getInt(i);
            if (nodeEdges[node] != null && visitStamp[node] != groupStamp) {
                visitStamp[node] = groupStamp;
                seeds.add(node);
            }
        }
        return seeds;
    }

    private Floods flood(IntArrayList seeds) {
        int searchStamp = ++stamp;
        Floods floods = new Floods(seeds.size(), searchStamp);
        IntArrayList active = new IntArrayList();
        for (int i = 0; i < seeds.size(); i++) {
            int seed = seeds.getInt(i);
            visitStamp[seed] = searchStamp;
            visitFlood[seed] = i;
            floods.queues.get(i).enqueue(seed);
            floods.visited.get(i).add(seed);
            active.add(i);
        }
        while (active.size() > 1) {
            for (int i = 0; i < active.size(); i++) {
                int flood = active.getInt(i);
                if (floods.parent[flood] != flood || floods.queues.get(flood).isEmpty()) {
                    continue;
                }
                int node = floods.queues.get(flood).dequeueInt();
                IntArrayList edges = nodeEdges[node];
                for (int j = 0; j < edges.size(); j++) {
                    int other = other(edges.getInt(j), node);
                    int current = floods.find(flood);
                    if (visitStamp[other] != searchStamp) {
                        visitStamp[other] = searchStamp;
                        visitFlood[other] = current;
                        floods.queues.get(current).enqueue(other);
                        floods.visited.get(current).add(other);
                    } else {
                        floods.union(current, floods.find(visitFlood[other]));
                    }
                }
            }
            int kept = 0;
            for (int i = 0; i < active.size(); i++) {
                int flood = active.getInt(i);
                if (floods.parent[flood] == flood && !floods.queues.get(flood).isEmpty()) {
                    active.set(kept++, flood);
                }
            }
            active.size(kept);
        }
        floods.running = active.isEmpty() ? -1 : active.getInt(0);
        return floods;
    }

    private void finish(Floods floods, IntArrayList newNodes, Inheritance inherited, IntOpenHashSet candidates, IntOpenHashSet touched) {
        IntArrayList roots = new IntArrayList();
        for (int flood = 0; flood < floods.parent.length; flood++) {
            if (floods.parent[flood] == flood) {
                roots.add(flood);
            }
        }
        int groupCount = roots.size();
        List<Int2LongOpenHashMap> sources = new ArrayList<>(groupCount);
        Int2LongOpenHashMap visitedOcts = new Int2LongOpenHashMap();
        Int2LongOpenHashMap visitedNodes = new Int2LongOpenHashMap();
        int runningGroup = -1;
        for (int g = 0; g < groupCount; g++) {
            int root = roots.getInt(g);
            if (root == floods.running) {
                runningGroup = g;
            }
            Int2LongOpenHashMap groupSources = new Int2LongOpenHashMap();
            IntArrayList visited = floods.visited.get(root);
            for (int i = 0; i < visited.size(); i++) {
                int node = visited.getInt(i);
                int component = nodeComponent[node];
                if (component >= 0) {
                    groupSources.addTo(component, nodeOcts[node]);
                    visitedOcts.addTo(component, nodeOcts[node]);
                    visitedNodes.addTo(component, 1);
                } else {
                    inherited.addTo(node, groupSources);
                }
            }
            sources.add(groupSources);
        }
        if (runningGroup >= 0) {
            Int2LongOpenHashMap groupSources = sources.get(runningGroup);
            for (int i = 0; i < newNodes.size(); i++) {
                int node = newNodes.getInt(i);
                if (visitStamp[node] != floods.stamp) {
                    inherited.addTo(node, groupSources);
                }
            }
            for (int component : candidates) {
                if (componentNodes[component] != null && componentNodes[component].size() > visitedNodes.get(component)) {
                    groupSources.addTo(component, componentOcts[component] - visitedOcts.get(component));
                }
            }
        }
        int[] ids = claim(sources, runningGroup);
        boolean[] created = new boolean[groupCount];
        for (int g = 0; g < groupCount; g++) {
            if (ids[g] == -1) {
                ids[g] = newComponent();
                created[g] = true;
            }
        }
        for (int g = 0; g < groupCount; g++) {
            if (g == runningGroup) {
                continue;
            }
            IntArrayList visited = floods.visited.get(roots.getInt(g));
            for (int i = 0; i < visited.size(); i++) {
                assign(visited.getInt(i), ids[g]);
            }
        }
        if (runningGroup >= 0) {
            relabelRunning(floods, roots.getInt(runningGroup), ids[runningGroup], newNodes, candidates);
        }
        IntOpenHashSet maybeEmpty = new IntOpenHashSet(candidates);
        for (Int2LongOpenHashMap groupSources : sources) {
            maybeEmpty.addAll(groupSources.keySet());
        }
        IntArrayList removed = new IntArrayList();
        for (int component : maybeEmpty) {
            if (componentNodes[component] != null && componentNodes[component].isEmpty()) {
                removed.add(component);
            }
        }
        report(sources, ids, created, removed, touched);
    }

    private int[] claim(List<Int2LongOpenHashMap> sources, int runningGroup) {
        int groupCount = sources.size();
        int[] ids = new int[groupCount];
        Arrays.fill(ids, -1);
        IntOpenHashSet claimed = new IntOpenHashSet();
        if (runningGroup >= 0) {
            int best = -1;
            long bestOcts = -1;
            for (Int2LongMap.Entry entry : sources.get(runningGroup).int2LongEntrySet()) {
                if (entry.getLongValue() > bestOcts) {
                    best = entry.getIntKey();
                    bestOcts = entry.getLongValue();
                }
            }
            if (best >= 0) {
                ids[runningGroup] = best;
                claimed.add(best);
            }
        }
        List<Offer> offers = new ArrayList<>();
        for (int g = 0; g < groupCount; g++) {
            if (g == runningGroup) {
                continue;
            }
            for (Int2LongMap.Entry entry : sources.get(g).int2LongEntrySet()) {
                offers.add(new Offer(entry.getLongValue(), g, entry.getIntKey()));
            }
        }
        offers.sort((first, second) -> Long.compare(second.octs, first.octs));
        for (Offer offer : offers) {
            if (ids[offer.group] == -1 && !claimed.contains(offer.component)) {
                ids[offer.group] = offer.component;
                claimed.add(offer.component);
            }
        }
        return ids;
    }

    private void relabelRunning(Floods floods, int root, int id, IntArrayList newNodes, IntOpenHashSet candidates) {
        IntArrayList visited = floods.visited.get(root);
        for (int i = 0; i < visited.size(); i++) {
            assign(visited.getInt(i), id);
        }
        for (int i = 0; i < newNodes.size(); i++) {
            int node = newNodes.getInt(i);
            if (visitStamp[node] != floods.stamp) {
                assign(node, id);
            }
        }
        for (int component : candidates) {
            if (component == id || componentNodes[component] == null) {
                continue;
            }
            for (int node : componentNodes[component].toIntArray()) {
                if (visitStamp[node] != floods.stamp) {
                    assign(node, id);
                }
            }
        }
    }

    private void report(List<Int2LongOpenHashMap> sources, int[] ids, boolean[] created, IntArrayList removed, IntOpenHashSet touched) {
        List<Reshape.Group> groups = new ArrayList<>(ids.length);
        for (int g = 0; g < ids.length; g++) {
            Int2LongOpenHashMap groupSources = sources.get(g);
            int[] sourceIds = groupSources.keySet().toIntArray();
            Arrays.sort(sourceIds);
            long[] sourceOcts = new long[sourceIds.length];
            for (int i = 0; i < sourceIds.length; i++) {
                sourceOcts[i] = groupSources.get(sourceIds[i]);
            }
            groups.add(new Reshape.Group(ids[g], created[g], sourceIds, sourceOcts));
            touched.remove(ids[g]);
        }
        for (int i = 0; i < removed.size(); i++) {
            int component = removed.getInt(i);
            touched.remove(component);
            componentNodes[component] = null;
            liveComponents--;
        }
        IntArrayList changed = new IntArrayList();
        for (int component : touched) {
            if (componentNodes[component] != null) {
                changed.add(component);
            }
        }
        if (!groups.isEmpty() || !removed.isEmpty() || !changed.isEmpty()) {
            listener.reshaped(new Reshape(List.copyOf(groups), removed.toIntArray(), changed.toIntArray()));
        }
        freeComponents.addAll(removed);
    }

    private Old snapshot(Placed placed) {
        int count = placed.cellStart == null ? placed.nodes.length : placed.fragMask.length;
        long[] masks = new long[count];
        int[] components = new int[count];
        for (int i = 0; i < count; i++) {
            masks[i] = placed.mask(i);
            components[i] = nodeComponent[placed.node(i)];
        }
        return new Old(masks, components, placed.cellStart);
    }

    private void inherit(Placed placed, Old old, Inheritance inherited) {
        if (placed.nodes.length == 0 || old.masks.length == 0) {
            return;
        }
        for (int cell = 0; cell < VoxelSection.CELLS; cell++) {
            int oldStart = old.cellStart == null ? 0 : old.cellStart[cell];
            int oldEnd = old.cellStart == null ? old.masks.length : old.cellStart[cell + 1];
            for (int i = placed.start(cell); i < placed.end(cell); i++) {
                long mask = placed.mask(i);
                int node = placed.node(i);
                for (int j = oldStart; j < oldEnd; j++) {
                    int overlap = Long.bitCount(mask & old.masks[j]);
                    if (overlap > 0 && old.components[j] >= 0) {
                        inherited.add(node, old.components[j], overlap);
                    }
                }
            }
        }
    }

    private void removeNodes(Placed placed, IntOpenHashSet candidates, IntArrayList endpoints) {
        for (int node : placed.nodes) {
            int component = nodeComponent[node];
            if (component >= 0) {
                candidates.add(component);
            }
            IntArrayList edges = nodeEdges[node];
            for (int i = 0; i < edges.size(); i++) {
                int edge = edges.getInt(i);
                int other = other(edge, node);
                nodeEdges[other].rem(edge);
                endpoints.add(other);
                freeEdge(edge);
            }
            detach(node);
            nodeEdges[node] = null;
            freeNodes.add(node);
            liveNodes--;
        }
    }

    private int flags(int node) {
        long key = nodeSection[node];
        Placed placed = sections.get(key);
        int sides = 0;
        if (placed.cellStart == null) {
            sides = 63;
        } else {
            int local = nodeLocal[node];
            for (int f = placed.nodeFragStart[local]; f < placed.nodeFragStart[local + 1] && sides != 63; f++) {
                int fragment = placed.nodeFrags[f];
                int cell = placed.fragCell[fragment];
                for (int direction = 0; direction < 6; direction++) {
                    if ((sides >> direction & 1) == 0 && onSide(cell, direction) && OctreeMasks.facePlane(placed.fragMask[fragment], direction) != 0) {
                        sides |= 1 << direction;
                    }
                }
            }
        }
        int sectionY = SectionKeys.y(key);
        int flags = 0;
        for (int direction = 0; direction < 6; direction++) {
            if ((sides >> direction & 1) == 0) {
                continue;
            }
            if (direction == OctreeMasks.PY && sectionY == maxSectionY) {
                flags |= SKY;
            } else if (direction == OctreeMasks.NY && sectionY == minSectionY) {
                continue;
            } else if (!sections.containsKey(SectionKeys.offset(key, direction))) {
                flags |= FRONTIER;
            }
        }
        return flags;
    }

    private void refreshFlags(Placed placed, int direction, IntOpenHashSet touched) {
        if (placed == null || placed.nodes.length == 0) {
            return;
        }
        if (placed.cellStart == null) {
            setFlags(placed.nodes[0], flags(placed.nodes[0]), touched);
            return;
        }
        IntOpenHashSet nodes = new IntOpenHashSet();
        for (int u = 0; u < 8; u++) {
            for (int v = 0; v < 8; v++) {
                int cell = boundaryCell(direction, u, v);
                for (int i = placed.start(cell); i < placed.end(cell); i++) {
                    nodes.add(placed.node(i));
                }
            }
        }
        for (int node : nodes) {
            setFlags(node, flags(node), touched);
        }
    }

    private void setFlags(int node, int flags, IntOpenHashSet touched) {
        int old = nodeFlags[node];
        if (old == flags) {
            return;
        }
        int component = nodeComponent[node];
        if (component >= 0) {
            componentSky[component] += (flags & SKY) - (old & SKY);
            componentFrontier[component] += ((flags & FRONTIER) - (old & FRONTIER)) / FRONTIER;
            touched.add(component);
        }
        nodeFlags[node] = (byte) flags;
    }

    private static boolean onSide(int cell, int direction) {
        int coordinate = switch (direction >> 1) {
            case 0 -> cell & 7;
            case 1 -> cell >> 6;
            default -> cell >> 3 & 7;
        };
        return coordinate == ((direction & 1) == 1 ? 7 : 0);
    }

    private void assign(int node, int component) {
        if (nodeComponent[node] == component) {
            return;
        }
        detach(node);
        IntArrayList nodes = componentNodes[component];
        nodeSlot[node] = nodes.size();
        nodes.add(node);
        nodeComponent[node] = component;
        componentOcts[component] += nodeOcts[node];
        componentSky[component] += nodeFlags[node] & SKY;
        componentFrontier[component] += (nodeFlags[node] & FRONTIER) / FRONTIER;
    }

    private void detach(int node) {
        int component = nodeComponent[node];
        if (component < 0) {
            return;
        }
        IntArrayList nodes = componentNodes[component];
        int slot = nodeSlot[node];
        int last = nodes.removeInt(nodes.size() - 1);
        if (last != node) {
            nodes.set(slot, last);
            nodeSlot[last] = slot;
        }
        componentOcts[component] -= nodeOcts[node];
        componentSky[component] -= nodeFlags[node] & SKY;
        componentFrontier[component] -= (nodeFlags[node] & FRONTIER) / FRONTIER;
        nodeComponent[node] = -1;
    }

    private int newComponent() {
        int component;
        if (!freeComponents.isEmpty()) {
            component = freeComponents.removeInt(freeComponents.size() - 1);
        } else {
            if (componentCapacity == componentNodes.length) {
                int size = componentCapacity * 2;
                componentNodes = Arrays.copyOf(componentNodes, size);
                componentOcts = Arrays.copyOf(componentOcts, size);
                componentSky = Arrays.copyOf(componentSky, size);
                componentFrontier = Arrays.copyOf(componentFrontier, size);
            }
            component = componentCapacity++;
        }
        componentNodes[component] = new IntArrayList();
        componentOcts[component] = 0;
        componentSky[component] = 0;
        componentFrontier[component] = 0;
        liveComponents++;
        return component;
    }

    /**
     * Splits a section into fragments and groups them into nodes, without touching any graph, so it may run on any
     * thread. Pass the result to {@link #setSection(int, int, int, Layout)} of a graph with the same rule.
     */
    public static Layout layout(VoxelSection section, ConnectRule rule) {
        if (section.isEmpty()) {
            return new Layout(section, rule, new int[0], null, null, null, null, null, null);
        }
        if (section.isFull()) {
            return new Layout(section, rule, new int[]{VoxelSection.OCTS}, null, null, null, null, null, null);
        }
        long[] pockets = new long[VoxelSection.MAX_POCKETS];
        int[] cellStart = new int[VoxelSection.CELLS + 1];
        LongArrayList masks = new LongArrayList();
        ShortArrayList cells = new ShortArrayList();
        for (int cell = 0; cell < VoxelSection.CELLS; cell++) {
            cellStart[cell] = masks.size();
            int count = section.pockets(cell, rule, pockets);
            for (int i = 0; i < count; i++) {
                masks.add(pockets[i]);
                cells.add((short) cell);
            }
        }
        cellStart[VoxelSection.CELLS] = masks.size();
        int fragments = masks.size();
        long[] fragMask = masks.toLongArray();
        int[] parent = new int[fragments];
        for (int i = 0; i < fragments; i++) {
            parent[i] = i;
        }
        uniteInside(new Placed(section, null, cellStart, fragMask, null, null, null, null), rule, parent);
        int[] fragNode = new int[fragments];
        int[] localOf = new int[fragments];
        Arrays.fill(localOf, -1);
        int nodeCount = 0;
        for (int i = 0; i < fragments; i++) {
            int root = find(parent, i);
            if (localOf[root] < 0) {
                localOf[root] = nodeCount++;
            }
            fragNode[i] = localOf[root];
        }
        int[] nodeFragStart = new int[nodeCount + 1];
        int[] octs = new int[nodeCount];
        for (int i = 0; i < fragments; i++) {
            nodeFragStart[fragNode[i] + 1]++;
            octs[fragNode[i]] += Long.bitCount(fragMask[i]);
        }
        for (int local = 0; local < nodeCount; local++) {
            nodeFragStart[local + 1] += nodeFragStart[local];
        }
        int[] nodeFrags = new int[fragments];
        int[] fill = Arrays.copyOf(nodeFragStart, nodeCount);
        for (int i = 0; i < fragments; i++) {
            nodeFrags[fill[fragNode[i]]++] = i;
        }
        return new Layout(section, rule, octs, cellStart, fragMask, cells.toShortArray(), fragNode, nodeFragStart, nodeFrags);
    }

    private Placed place(long key, Layout layout) {
        int[] nodes = new int[layout.nodeOcts.length];
        for (int local = 0; local < nodes.length; local++) {
            nodes[local] = addNode(key, local, layout.nodeOcts[local]);
        }
        return new Placed(layout.section, nodes, layout.cellStart, layout.fragMask, layout.fragCell, layout.fragNode, layout.nodeFragStart, layout.nodeFrags);
    }

    /**
     * Joins the fragments of a mixed section that connect across cells inside it.
     */
    private static void uniteInside(Placed placed, ConnectRule rule, int[] parent) {
        Linker unite = (first, second, area) -> {
            int a = find(parent, first);
            int b = find(parent, second);
            if (a != b) {
                parent[Math.max(a, b)] = Math.min(a, b);
            }
        };
        for (int cellY = 0; cellY < 8; cellY++) {
            for (int cellZ = 0; cellZ < 8; cellZ++) {
                for (int cellX = 0; cellX < 8; cellX++) {
                    int cell = VoxelSection.cell(cellX, cellY, cellZ);
                    if (cellX < 7) {
                        linkCells(placed, cell, placed, VoxelSection.cell(cellX + 1, cellY, cellZ), OctreeMasks.PX, rule, unite);
                    }
                    if (cellY < 7) {
                        linkCells(placed, cell, placed, VoxelSection.cell(cellX, cellY + 1, cellZ), OctreeMasks.PY, rule, unite);
                    }
                    if (cellZ < 7) {
                        linkCells(placed, cell, placed, VoxelSection.cell(cellX, cellY, cellZ + 1), OctreeMasks.PZ, rule, unite);
                    }
                }
            }
        }
    }

    private static int find(int[] parent, int index) {
        int root = index;
        while (parent[root] != root) {
            root = parent[root];
        }
        while (parent[index] != root) {
            int next = parent[index];
            parent[index] = root;
            index = next;
        }
        return root;
    }

    private int addNode(long key, int local, int octs) {
        int node;
        if (!freeNodes.isEmpty()) {
            node = freeNodes.removeInt(freeNodes.size() - 1);
        } else {
            if (nodeCapacity == nodeSection.length) {
                int size = nodeCapacity * 2;
                nodeSection = Arrays.copyOf(nodeSection, size);
                nodeLocal = Arrays.copyOf(nodeLocal, size);
                nodeOcts = Arrays.copyOf(nodeOcts, size);
                nodeComponent = Arrays.copyOf(nodeComponent, size);
                nodeSlot = Arrays.copyOf(nodeSlot, size);
                nodeFlags = Arrays.copyOf(nodeFlags, size);
                visitStamp = Arrays.copyOf(visitStamp, size);
                visitFlood = Arrays.copyOf(visitFlood, size);
                nodeEdges = Arrays.copyOf(nodeEdges, size);
            }
            node = nodeCapacity++;
        }
        nodeSection[node] = key;
        nodeLocal[node] = local;
        nodeOcts[node] = octs;
        nodeComponent[node] = -1;
        nodeFlags[node] = 0;
        visitStamp[node] = 0;
        nodeEdges[node] = new IntArrayList(4);
        liveNodes++;
        return node;
    }

    private void freeEdge(int edge) {
        edgeA[edge] = -1;
        edgeB[edge] = -1;
        freeEdges.add(edge);
        liveEdges--;
    }

    private void addEdges(Long2IntOpenHashMap areas, IntOpenHashSet candidates) {
        for (Long2IntMap.Entry entry : areas.long2IntEntrySet()) {
            int a = (int) (entry.getLongKey() >>> 32);
            int b = (int) entry.getLongKey();
            int edge;
            if (!freeEdges.isEmpty()) {
                edge = freeEdges.removeInt(freeEdges.size() - 1);
            } else {
                if (edgeCapacity == edgeA.length) {
                    int size = edgeCapacity * 2;
                    edgeA = Arrays.copyOf(edgeA, size);
                    edgeB = Arrays.copyOf(edgeB, size);
                    edgeArea = Arrays.copyOf(edgeArea, size);
                }
                edge = edgeCapacity++;
            }
            edgeA[edge] = a;
            edgeB[edge] = b;
            edgeArea[edge] = entry.getIntValue();
            nodeEdges[a].add(edge);
            nodeEdges[b].add(edge);
            liveEdges++;
            if (nodeComponent[a] >= 0) {
                candidates.add(nodeComponent[a]);
            }
            if (nodeComponent[b] >= 0) {
                candidates.add(nodeComponent[b]);
            }
        }
        areas.clear();
    }

    private void linkSections(Placed placed, Placed neighbour, int direction, Long2IntOpenHashMap areas) {
        if (placed.nodes.length == 0 || neighbour.nodes.length == 0) {
            return;
        }
        if (placed.section.isFull() && neighbour.section.isFull()) {
            if (rule.connects(placed.section.uniformClass(), neighbour.section.uniformClass())) {
                areas.addTo(pair(placed.nodes[0], neighbour.nodes[0]), 32 * 32);
            }
            return;
        }
        int opposite = OctreeMasks.opposite(direction);
        Linker link = (first, second, area) -> areas.addTo(pair(placed.node(first), neighbour.node(second)), area);
        for (int u = 0; u < 8; u++) {
            for (int v = 0; v < 8; v++) {
                linkCells(placed, boundaryCell(direction, u, v), neighbour, boundaryCell(opposite, u, v), direction, rule, link);
            }
        }
    }

    /**
     * Reports every pair of fragments of two touching cells that share linked faces, with how many.
     */
    private static void linkCells(Placed a, int cellA, Placed b, int cellB, int direction, ConnectRule rule, Linker linker) {
        int startA = a.start(cellA);
        int endA = a.end(cellA);
        int startB = b.start(cellB);
        int endB = b.end(cellB);
        boolean simple = !a.section.hasClasses() && !a.section.hasCuts() && !b.section.hasClasses() && !b.section.hasCuts();
        if (simple && !rule.connects(a.section.uniformClass(), b.section.uniformClass())) {
            return;
        }
        int opposite = OctreeMasks.opposite(direction);
        for (int i = startA; i < endA; i++) {
            long planeA = OctreeMasks.facePlane(a.mask(i), direction);
            if (planeA == 0) {
                continue;
            }
            for (int j = startB; j < endB; j++) {
                long shared = planeA & OctreeMasks.facePlane(b.mask(j), opposite);
                if (shared == 0) {
                    continue;
                }
                int area;
                if (simple) {
                    area = Long.bitCount(shared);
                } else {
                    area = 0;
                    while (shared != 0) {
                        int k = Long.numberOfTrailingZeros(shared);
                        shared &= shared - 1;
                        if (VoxelSection.linked(a.section, cellA, FACE_BITS[direction * 16 + k], b.section, cellB, FACE_BITS[opposite * 16 + k], direction, rule)) {
                            area++;
                        }
                    }
                }
                if (area > 0) {
                    linker.link(i, j, area);
                }
            }
        }
    }

    private static long pair(int a, int b) {
        return (long) a << 32 | (b & 0xFFFFFFFFL);
    }

    /**
     * The cell at {@code (u, v)} on the side of a section facing {@code direction}.
     */
    private static int boundaryCell(int direction, int u, int v) {
        int edge = (direction & 1) == 1 ? 7 : 0;
        return switch (direction >> 1) {
            case 0 -> VoxelSection.cell(edge, u, v);
            case 1 -> VoxelSection.cell(u, edge, v);
            default -> VoxelSection.cell(u, v, edge);
        };
    }

    private static int[] faceBits() {
        int[] bits = new int[6 * 16];
        for (int direction = 0; direction < 6; direction++) {
            long face = OctreeMasks.face(direction);
            for (int k = 0; k < 16; k++) {
                bits[direction * 16 + k] = Long.numberOfTrailingZeros(face);
                face &= face - 1;
            }
        }
        return bits;
    }

    /**
     * Receives one fragment of a node, as its cell and member mask.
     */
    @FunctionalInterface
    public interface FragmentVisitor {

        void visit(int cell, long mask);
    }

    /**
     * Receives one face on the boundary of a component, as the oct outside it and the direction it lies in.
     */
    @FunctionalInterface
    public interface BoundaryVisitor {

        void visit(long x, long y, long z, int direction);
    }

    /**
     * Receives every change a flush makes to the components.
     */
    @FunctionalInterface
    public interface Listener {

        void reshaped(Reshape reshape);
    }

    /**
     * What one applied group of sections did to the components.
     *
     * @param groups  every component the change regrouped, as it is now
     * @param removed components that no longer exist. Their ids may be reused by later flushes.
     * @param changed components that didn't regroup but whose sky or unloaded counts changed
     */
    /**
     * Receives one fragment of a cell with its node and member mask.
     */
    @FunctionalInterface
    public interface CellFragmentVisitor {

        void visit(int node, long mask);
    }

    public record Reshape(List<Group> groups, int[] removed, int[] changed) {

        /**
         * A component after the change. {@code sources} are the components its octs belonged to before, with how many of
         * its current octs came from each. Octs that weren't members before have no source. The component kept the id of
         * one of its sources unless {@code created}.
         */
        public record Group(int component, boolean created, int[] sources, long[] sourceOcts) {
        }
    }

    /**
     * A section in the graph. A mixed section keeps its fragments sorted by cell, from {@code cellStart[cell]} to
     * {@code cellStart[cell + 1]}. Fragment {@code i} has the members {@code fragMask[i]} of cell {@code fragCell[i]}, and
     * belongs to {@code nodes[fragNode[i]]}. The fragments of local node {@code n} are {@code nodeFrags} from
     * {@code nodeFragStart[n]} to {@code nodeFragStart[n + 1]}. A full or empty section has no fragments, and the
     * accessors then treat a full section as one fragment per cell with every bit set.
     */
    private record Placed(VoxelSection section, int[] nodes, int[] cellStart, long[] fragMask, short[] fragCell,
                          int[] fragNode, int[] nodeFragStart, int[] nodeFrags) {

        int start(int cell) {
            return cellStart == null ? 0 : cellStart[cell];
        }

        int end(int cell) {
            return cellStart == null ? nodes.length : cellStart[cell + 1];
        }

        long mask(int fragment) {
            return cellStart == null ? OctreeMasks.ALL : fragMask[fragment];
        }

        int node(int fragment) {
            return cellStart == null ? nodes[0] : nodes[fragNode[fragment]];
        }
    }

    /**
     * A section split into fragments and grouped into nodes, ready to place. Made by {@link #layout}.
     */
    public static final class Layout {

        private final VoxelSection section;
        private final ConnectRule rule;
        private final int[] nodeOcts;
        private final int[] cellStart;
        private final long[] fragMask;
        private final short[] fragCell;
        private final int[] fragNode;
        private final int[] nodeFragStart;
        private final int[] nodeFrags;

        private Layout(VoxelSection section, ConnectRule rule, int[] nodeOcts, int[] cellStart, long[] fragMask, short[] fragCell, int[] fragNode, int[] nodeFragStart, int[] nodeFrags) {
            this.section = section;
            this.rule = rule;
            this.nodeOcts = nodeOcts;
            this.cellStart = cellStart;
            this.fragMask = fragMask;
            this.fragCell = fragCell;
            this.fragNode = fragNode;
            this.nodeFragStart = nodeFragStart;
            this.nodeFrags = nodeFrags;
        }

        public VoxelSection section() {
            return section;
        }
    }

    /**
     * Receives a pair of fragments of two touching cells, and the number of linked faces between them.
     */
    @FunctionalInterface
    private interface Linker {

        void link(int first, int second, int area);
    }

    private record Old(long[] masks, int[] components, int[] cellStart) {
    }

    private record Offer(long octs, int group, int component) {
    }

    private static final class Floods {

        final int[] parent;
        final List<IntArrayFIFOQueue> queues;
        final List<IntArrayList> visited;
        final int stamp;
        int running;

        Floods(int count, int stamp) {
            this.stamp = stamp;
            parent = new int[count];
            queues = new ArrayList<>(count);
            visited = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                parent[i] = i;
                queues.add(new IntArrayFIFOQueue());
                visited.add(new IntArrayList());
            }
        }

        int find(int flood) {
            int root = flood;
            while (parent[root] != root) {
                root = parent[root];
            }
            while (parent[flood] != root) {
                int next = parent[flood];
                parent[flood] = root;
                flood = next;
            }
            return root;
        }

        void union(int first, int second) {
            if (first == second) {
                return;
            }
            int big = visited.get(first).size() >= visited.get(second).size() ? first : second;
            int small = big == first ? second : first;
            parent[small] = big;
            IntArrayFIFOQueue from = queues.get(small);
            IntArrayFIFOQueue to = queues.get(big);
            while (!from.isEmpty()) {
                to.enqueue(from.dequeueInt());
            }
            visited.get(big).addAll(visited.get(small));
            visited.set(small, new IntArrayList(0));
        }
    }

    /**
     * The old components each new node's octs came from, with how many octs.
     */
    private static final class Inheritance {

        private final Int2ObjectOpenHashMap<Int2LongOpenHashMap> byNode = new Int2ObjectOpenHashMap<>();

        void add(int node, int component, long octs) {
            Int2LongOpenHashMap map = byNode.get(node);
            if (map == null) {
                map = new Int2LongOpenHashMap(2);
                byNode.put(node, map);
            }
            map.addTo(component, octs);
        }

        void addTo(int node, Int2LongOpenHashMap sources) {
            Int2LongOpenHashMap map = byNode.get(node);
            if (map == null) {
                return;
            }
            for (Int2LongMap.Entry entry : map.int2LongEntrySet()) {
                sources.addTo(entry.getIntKey(), entry.getLongValue());
            }
        }
    }
}
