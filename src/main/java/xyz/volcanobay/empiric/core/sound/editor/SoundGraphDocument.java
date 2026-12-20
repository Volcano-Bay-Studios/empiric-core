package xyz.volcanobay.empiric.core.sound.editor;

import xyz.volcanobay.empiric.core.data.DataException;
import xyz.volcanobay.empiric.core.data.tree.DataNode;
import xyz.volcanobay.empiric.core.data.value.DataObject;
import xyz.volcanobay.empiric.core.sound.SoundGraph;
import xyz.volcanobay.empiric.core.sound.SoundNodeRegistry;
import xyz.volcanobay.empiric.core.sound.SoundNodeType;
import xyz.volcanobay.empiric.core.circuit.CircuitLink;
import xyz.volcanobay.empiric.core.circuit.CircuitNode;
import xyz.volcanobay.empiric.core.ui.graph.GraphNodeType;
import xyz.volcanobay.empiric.core.ui.graph.GraphPalette;
import xyz.volcanobay.empiric.core.circuit.CircuitPort;
import xyz.volcanobay.empiric.core.ui.graph.LinkWidget;
import xyz.volcanobay.empiric.core.ui.graph.NodeContext;
import xyz.volcanobay.empiric.core.circuit.Circuit;
import xyz.volcanobay.empiric.core.ui.layout.Align;
import xyz.volcanobay.empiric.core.ui.layout.FlexLayout;
import xyz.volcanobay.empiric.core.ui.layout.Length;
import xyz.volcanobay.empiric.core.ui.Widget;
import xyz.volcanobay.empiric.core.ui.widget.Label;
import xyz.volcanobay.empiric.core.ui.widget.NumberField;
import xyz.volcanobay.empiric.core.ui.widget.TextField;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * A sound definition as an editable node graph. Definition inputs, the gate and the output appear as their own nodes.
 * Node settings without a port, such as a modal node's modes, are kept per node as {@link #params}.
 *
 * <p>An embedded definition appears as one node whose ports are that definition's inputs. Opening one needs a resolver
 * to look those inputs up.
 */
public final class SoundGraphDocument {

    /** The node type for a definition input. */
    public static final String INPUT = "empiric:editor/input";
    /** The node type for the voice's gate. */
    public static final String GATE = "empiric:editor/gate";
    /** The node type that marks the definition's output. */
    public static final String OUTPUT = "empiric:editor/output";
    /** The node type for another definition used as one node. */
    public static final String EMBED = "empiric:editor/embed";

    private static final String SIGNAL = "sound_signal";
    private static final int SIGNAL_COLOR = 0xFF7FB2E5;
    private static final int FIELD_WIDTH = 50;
    private static final int FIELD_HEIGHT = 12;
    private static final int LABEL_WIDTH = 38;
    private static final float NODE_GAP = 20;
    private static final int SORT_SWEEPS = 6;
    private static final String NAME = "name";
    private static final String GRAPH = "graph";
    private static final String EMBED_VALUE = "in:";
    private static final String IN = "in";
    private static final String OUT = "out";
    private static final float COLUMN_WIDTH = 190;

    private final SoundNodeRegistry registry;
    private final Function<String, SoundGraph> resolver;
    private final Circuit graph = new Circuit();
    private final Map<Integer, DataNode> params = new HashMap<>();
    private double tail;
    private String lod = "";
    private double lodDistance;
    private boolean legato;

    private SoundGraphDocument(SoundNodeRegistry registry, Function<String, SoundGraph> resolver) {
        this.registry = registry;
        this.resolver = resolver;
    }

    /** A saved copy of a document's whole state, for undo. */
    public record Snapshot(List<CircuitNode> nodes, List<CircuitLink> links, Map<Integer, DataNode> params, double tail, String lod, double lodDistance,
                           boolean legato) {

        /** Whether two snapshots hold the same content. */
        public boolean sameAs(Snapshot other) {
            if (nodes.size() != other.nodes.size() || !links.equals(other.links) || !params.equals(other.params)) {
                return false;
            }
            if (tail != other.tail || lodDistance != other.lodDistance || !lod.equals(other.lod) || legato != other.legato) {
                return false;
            }
            for (int i = 0; i < nodes.size(); i++) {
                CircuitNode a = nodes.get(i);
                CircuitNode b = other.nodes.get(i);
                if (a.id != b.id || a.x != b.x || a.y != b.y || !a.type.equals(b.type) || !a.values.equals(b.values)) {
                    return false;
                }
            }
            return true;
        }
    }

    /**
     * What a definition needs in order to play elsewhere.
     *
     * @param graphs the ids of its LOD variant and embedded definitions, including theirs
     * @param samples the ids of the recordings they play
     */
    public record Dependencies(Set<String> graphs, Set<String> samples) {
    }

    /** Finds everything a definition depends on. Ids the resolver doesn't know are still listed. */
    public static Dependencies dependencies(SoundGraph root, Function<String, SoundGraph> resolver) {
        Set<String> graphs = new LinkedHashSet<>();
        Set<String> samples = new LinkedHashSet<>();
        collect(root, resolver, graphs, samples);
        return new Dependencies(graphs, samples);
    }

    private static void collect(SoundGraph graph, Function<String, SoundGraph> resolver, Set<String> graphs, Set<String> samples) {
        if (!graph.lod().isEmpty()) {
            follow(graph.lod(), resolver, graphs, samples);
        }
        if (graph.nodes() == null) {
            return;
        }
        for (String name : graph.nodes().keys()) {
            DataObject node = graph.nodes().getObject(name);
            if (node.has(GRAPH)) {
                follow(node.getString(GRAPH, ""), resolver, graphs, samples);
            } else if (node.has("sample")) {
                samples.add(node.getString("sample", ""));
            }
        }
    }

    private static void follow(String id, Function<String, SoundGraph> resolver, Set<String> graphs, Set<String> samples) {
        if (!graphs.add(id)) {
            return;
        }
        SoundGraph found = resolver.apply(id);
        if (found != null) {
            collect(found, resolver, graphs, samples);
        }
    }

    /** Whether a definition can be opened without a resolver, which needs it to embed no other definitions. */
    public static boolean isEditable(SoundGraph source) {
        if (source.nodes() == null) {
            return true;
        }
        for (String name : source.nodes().keys()) {
            if (source.nodes().getObject(name).has("graph")) {
                return false;
            }
        }
        return true;
    }

    /**
     * Builds a document from a definition and lays its nodes out from left to right.
     *
     * @throws DataException if the definition can't be edited or refers to something missing
     */
    public static SoundGraphDocument of(SoundGraph source, SoundNodeRegistry registry) {
        return of(source, registry, null);
    }

    /**
     * Builds a document that can also hold embedded definitions.
     *
     * @param resolver finds definitions by id, returning null for an unknown id
     * @throws DataException if the definition refers to something missing
     */
    public static SoundGraphDocument of(SoundGraph source, SoundNodeRegistry registry, Function<String, SoundGraph> resolver) {
        if (resolver == null && !isEditable(source)) {
            throw new DataException("Sounds that embed other sounds can't be edited in the graph");
        }
        SoundGraphDocument document = new SoundGraphDocument(registry, resolver);
        document.read(source);
        document.arrange();
        return document;
    }

    /** The palette for these documents. Palette ids are global, so call this once per id. */
    public static GraphPalette createPalette(String id, SoundNodeRegistry registry) {
        return createPalette(id, registry, null);
    }

    /**
     * The palette for documents that can hold embedded definitions.
     *
     * @param resolver finds definitions by id, returning null for an unknown id
     */
    public static GraphPalette createPalette(String id, SoundNodeRegistry registry, Function<String, SoundGraph> resolver) {
        LinkWidget.kindColor(SIGNAL, SIGNAL_COLOR);
        GraphPalette palette = GraphPalette.register(id).allowCycles(false);
        if (resolver != null) {
            palette.add(GraphNodeType.of(EMBED).title("Sound").description("Another sound used as one node, with its inputs as ports").category("Graph").color("accent").width(130)
                    .output(OUT, SIGNAL)
                    .dynamicInputs(SIGNAL, node -> embedPorts(resolver, node)));
        }
        palette.add(GraphNodeType.of(INPUT).title("Input").description("A named value that code or a slider sets while the sound plays").category("Graph").color("accent").width(130)
                .output(OUT, SIGNAL)
                .body(SoundGraphDocument::inputBody));
        palette.add(GraphNodeType.of(GATE).title("Gate").description("1 while the sound is held, 0 once it is released").category("Graph").color("accent").output(OUT, SIGNAL));
        palette.add(GraphNodeType.of(OUTPUT).title("Output").description("What the sound plays").category("Graph").color("focus").input(IN, SIGNAL));
        for (SoundNodeType type : registry.types()) {
            GraphNodeType node = GraphNodeType.of(type.id()).title(title(type.id())).category(category(type.id())).color("knob_hover").width(130);
            for (int i = 0; i < type.inputs().size(); i++) {
                String port = type.inputs().get(i);
                node.input(port, SIGNAL);
                if (i != type.gateInput()) {
                    double fallback = type.defaultValue(i);
                    node.portWidget(port, context -> {
                        NumberField field = new NumberField().compact();
                        field.size(Length.px(FIELD_WIDTH), Length.px(FIELD_HEIGHT));
                        field.bind(context.number(port, fallback));
                        field.visible(!context.linked(port));
                        field.watch(() -> context.linked(port), linked -> field.visible(!linked));
                        return field;
                    });
                }
            }
            for (String output : type.outputs()) {
                node.output(output, SIGNAL);
            }
            palette.add(node);
        }
        return palette;
    }

    private static List<CircuitPort> embedPorts(Function<String, SoundGraph> resolver, CircuitNode node) {
        List<CircuitPort> ports = new ArrayList<>();
        for (String input : embedInputs(resolver, node)) {
            ports.add(CircuitPort.of(input, SIGNAL));
        }
        return ports;
    }

    private static List<String> embedInputs(Function<String, SoundGraph> resolver, CircuitNode node) {
        String id = node.text(GRAPH, "");
        SoundGraph child = id.isEmpty() || resolver == null ? null : resolver.apply(id);
        if (child == null || child.inputs() == null) {
            return List.of();
        }
        return new ArrayList<>(child.inputs().keys());
    }

    private static Widget inputBody(NodeContext context) {
        Widget body = new Widget().layout(FlexLayout.column(2).align(Align.STRETCH));
        TextField name = new TextField();
        name.height(Length.px(FIELD_HEIGHT));
        name.bind(context.text(NAME, ""));
        body.add(name.hint("Input name"));
        body.add(numberRow(context, "Min", "min", 0, "Lowest value"));
        body.add(numberRow(context, "Max", "max", 1, "Highest value"));
        body.add(numberRow(context, "Start", "default", 0, "Value the sound starts with"));
        return body;
    }

    private static Widget numberRow(NodeContext context, String label, String key, double fallback, String hint) {
        Widget row = new Widget().layout(FlexLayout.row(3).align(Align.CENTER));
        Label text = new Label(label).textColor("text_dim");
        text.width(Length.px(LABEL_WIDTH));
        row.add(text);
        NumberField field = new NumberField().compact();
        field.size(Length.fill(1), Length.px(FIELD_HEIGHT));
        field.bind(context.number(key, fallback));
        row.add(field.hint(hint));
        return row;
    }

    private static String title(String id) {
        String friendly = switch (id) {
            case "empiric:eq" -> "EQ";
            case "empiric:biquad" -> "Simple Filter";
            case "empiric:svf" -> "Sweep Filter";
            case "empiric:waveshaper" -> "Wave Shaper";
            case "empiric:distortion" -> "Distortion";
            case "empiric:delay" -> "Echo Delay";
            case "empiric:comb" -> "Comb Delay";
            case "empiric:allpass" -> "Diffuser";
            case "empiric:modal" -> "Resonator";
            case "empiric:modal_bank" -> "Resonator Bank";
            case "empiric:body" -> "Instrument Body";
            case "empiric:lip_brass" -> "Brass Lips";
            case "empiric:steepen" -> "Brass Blare";
            default -> null;
        };
        if (friendly != null) {
            return friendly;
        }
        String path = id.substring(id.indexOf(':') + 1);
        StringBuilder title = new StringBuilder();
        for (String word : path.split("_")) {
            if (!word.isEmpty()) {
                title.append(title.isEmpty() ? "" : " ").append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
            }
        }
        return title.toString();
    }

    private static String category(String id) {
        return switch (id) {
            case "empiric:sine", "empiric:saw", "empiric:square", "empiric:fm" -> "Oscillators";
            case "empiric:white_noise", "empiric:pink_noise", "empiric:brown_noise", "empiric:random_trigger", "empiric:wander" -> "Noise";
            case "empiric:biquad", "empiric:svf", "empiric:modal", "empiric:modal_bank" -> "Filters";
            case "empiric:adsr", "empiric:envelope" -> "Envelopes";
            case "empiric:delay", "empiric:comb", "empiric:allpass" -> "Delays";
            case "empiric:sample", "empiric:granular" -> "Samples";
            case "empiric:bowed_string", "empiric:body", "empiric:lip_brass", "empiric:steepen" -> "Instruments";
            case "empiric:eq", "empiric:compressor", "empiric:distortion", "empiric:reverb", "empiric:chorus", "empiric:phaser", "empiric:bitcrusher" -> "Effects";
            case "empiric:add", "empiric:multiply", "empiric:map", "empiric:clamp", "empiric:smooth", "empiric:waveshaper", "empiric:power" -> "Maths";
            default -> "Other";
        };
    }

    private void read(SoundGraph source) {
        tail = source.tail();
        lod = source.lod();
        legato = source.legato();
        lodDistance = source.lodDistance();
        Map<String, CircuitNode> named = new HashMap<>();
        if (source.inputs() != null) {
            for (String name : source.inputs().keys()) {
                DataObject input = source.inputs().getObject(name);
                CircuitNode node = graph.add(INPUT, 0, 0);
                node.set(NAME, name);
                node.set("min", input.getDouble("min", 0));
                node.set("max", input.getDouble("max", 1));
                node.set("default", input.getDouble("default", input.getDouble("min", 0)));
                node.set("unit", input.getString("unit", ""));
                node.set("smoothing", input.getDouble("smoothing", 0.005));
                named.put("$" + name, node);
            }
        }
        if (source.nodes() != null) {
            for (String name : source.nodes().keys()) {
                if (source.nodes().getObject(name).has(GRAPH)) {
                    CircuitNode embed = graph.add(EMBED, 0, 0);
                    embed.set(NAME, name);
                    embed.set(GRAPH, source.nodes().getObject(name).getString(GRAPH, ""));
                    named.put(name, embed);
                    continue;
                }
                String typeId = source.nodes().getObject(name).getString("type", "");
                if (registry.get(typeId) == null) {
                    throw new DataException("Node " + name + " has unknown type " + typeId);
                }
                CircuitNode node = graph.add(typeId, 0, 0);
                node.set(NAME, name);
                named.put(name, node);
            }
            for (String name : source.nodes().keys()) {
                readNode(name, source.nodes().getObject(name), named);
            }
        }
        CircuitNode output = graph.add(OUTPUT, 0, 0);
        if (source.output() != null && !source.output().isEmpty()) {
            link(source.output(), output, IN, named);
        }
    }

    private void readNode(String name, DataObject definition, Map<String, CircuitNode> named) {
        CircuitNode node = named.get(name);
        if (node.type.equals(EMBED)) {
            readEmbed(node, definition, named);
            return;
        }
        SoundNodeType type = registry.get(node.type);
        DataNode nodeParams = DataNode.object();
        for (String key : definition.keys()) {
            if (key.equals("type")) {
                continue;
            }
            DataNode value = definition.node().get(key);
            if (!type.inputs().contains(key)) {
                nodeParams.put(key, value.copy());
            } else if (value.kind() == DataNode.Kind.NUMBER) {
                node.set(key, value.asNumber().doubleValue());
            } else {
                link(value.asString(), node, key, named);
            }
        }
        params.put(node.id, nodeParams);
    }

    private void readEmbed(CircuitNode node, DataObject definition, Map<String, CircuitNode> named) {
        for (String key : definition.keys()) {
            if (key.equals(GRAPH)) {
                continue;
            }
            DataNode value = definition.node().get(key);
            if (value.kind() == DataNode.Kind.NUMBER) {
                node.set(EMBED_VALUE + key, value.asNumber().doubleValue());
            } else {
                link(value.asString(), node, key, named);
            }
        }
    }

    private void link(String reference, CircuitNode to, String port, Map<String, CircuitNode> named) {
        if (reference.equals("$gate")) {
            CircuitNode gate = named.get(reference);
            if (gate == null) {
                gate = graph.add(GATE, 0, 0);
                named.put(reference, gate);
            }
            graph.connect(gate.id, OUT, to.id, port);
            return;
        }
        if (reference.startsWith("$")) {
            CircuitNode input = named.get(reference);
            if (input == null) {
                throw new DataException("Unknown input " + reference);
            }
            graph.connect(input.id, OUT, to.id, port);
            return;
        }
        int dot = reference.indexOf('.');
        String name = dot < 0 ? reference : reference.substring(0, dot);
        CircuitNode from = named.get(name);
        if (from == null) {
            throw new DataException("Unknown node " + name);
        }
        List<String> outputs = from.type.equals(EMBED) ? List.of(OUT) : registry.get(from.type).outputs();
        String output = dot < 0 ? outputs.getFirst() : reference.substring(dot + 1);
        if (!outputs.contains(output)) {
            throw new DataException("Node " + name + " has no output " + output);
        }
        graph.connect(from.id, output, to.id, port);
    }

    private void arrange() {
        Map<Integer, Integer> columnOf = new HashMap<>();
        for (CircuitNode node : graph.nodes) {
            columnOf.put(node.id, 0);
        }
        for (int pass = 0; pass < graph.nodes.size(); pass++) {
            for (CircuitLink link : graph.links) {
                columnOf.put(link.to, Math.max(columnOf.get(link.to), columnOf.get(link.from) + 1));
            }
        }
        int last = 0;
        for (int column : columnOf.values()) {
            last = Math.max(last, column);
        }
        List<List<CircuitNode>> columns = new ArrayList<>();
        for (int i = 0; i <= last; i++) {
            columns.add(new ArrayList<>());
        }
        for (CircuitNode node : graph.nodes) {
            columns.get(node.type.equals(OUTPUT) ? last : columnOf.get(node.id)).add(node);
        }
        for (int sweep = 0; sweep < SORT_SWEEPS; sweep++) {
            boolean upstream = sweep % 2 == 0;
            for (int i = 0; i <= last; i++) {
                sortColumn(columns.get(upstream ? i : last - i), columns, upstream);
            }
        }
        for (int i = 0; i <= last; i++) {
            float total = 0;
            for (CircuitNode node : columns.get(i)) {
                total += estimatedHeight(node) + NODE_GAP;
            }
            float y = -total / 2;
            for (CircuitNode node : columns.get(i)) {
                node.x = i * COLUMN_WIDTH;
                node.y = y;
                y += estimatedHeight(node) + NODE_GAP;
            }
        }
    }

    private void sortColumn(List<CircuitNode> column, List<List<CircuitNode>> columns, boolean upstream) {
        Map<Integer, Double> positions = new HashMap<>();
        for (List<CircuitNode> other : columns) {
            for (int i = 0; i < other.size(); i++) {
                positions.put(other.get(i).id, i - other.size() / 2.0);
            }
        }
        Map<Integer, Double> keys = new HashMap<>();
        for (CircuitNode node : column) {
            double sum = 0;
            int count = 0;
            for (CircuitLink link : graph.links) {
                if (upstream && link.to == node.id) {
                    sum += positions.get(link.from);
                    count++;
                } else if (!upstream && link.from == node.id) {
                    sum += positions.get(link.to);
                    count++;
                }
            }
            keys.put(node.id, count == 0 ? positions.get(node.id) : sum / count);
        }
        column.sort(Comparator.comparingDouble(node -> keys.get(node.id)));
    }

    private float estimatedHeight(CircuitNode node) {
        if (node.type.equals(INPUT)) {
            return 100;
        }
        SoundNodeType type = registry.get(node.type);
        int rows = type == null ? 1 : Math.max(type.inputs().size(), type.outputs().size());
        return 24 + rows * 16;
    }

    /** The graph to show and edit. */
    public Circuit graph() {
        return graph;
    }

    /** Copies the document's whole state. */
    public Snapshot snapshot() {
        List<CircuitNode> nodes = new ArrayList<>();
        for (CircuitNode node : graph.nodes) {
            nodes.add(copy(node));
        }
        List<CircuitLink> links = new ArrayList<>();
        for (CircuitLink link : graph.links) {
            links.add(new CircuitLink(link.from, link.output, link.to, link.input));
        }
        Map<Integer, DataNode> savedParams = new HashMap<>();
        for (Map.Entry<Integer, DataNode> entry : params.entrySet()) {
            savedParams.put(entry.getKey(), entry.getValue().copy());
        }
        return new Snapshot(nodes, links, savedParams, tail, lod, lodDistance, legato);
    }

    /** Puts the document back to a saved state, keeping the same {@link #graph} object. */
    public void restore(Snapshot snapshot) {
        graph.nodes.clear();
        for (CircuitNode node : snapshot.nodes()) {
            graph.nodes.add(copy(node));
        }
        graph.links.clear();
        for (CircuitLink link : snapshot.links()) {
            graph.links.add(new CircuitLink(link.from, link.output, link.to, link.input));
        }
        params.clear();
        for (Map.Entry<Integer, DataNode> entry : snapshot.params().entrySet()) {
            params.put(entry.getKey(), entry.getValue().copy());
        }
        tail = snapshot.tail();
        lod = snapshot.lod();
        lodDistance = snapshot.lodDistance();
        legato = snapshot.legato();
    }

    private static CircuitNode copy(CircuitNode node) {
        CircuitNode copied = new CircuitNode(node.id, node.type, node.x, node.y);
        copied.values.putAll(node.values);
        return copied;
    }

    /** The id of the cheaper definition used far away, or empty for none. */
    public String lod() {
        return lod;
    }

    public void setLod(String lod) {
        this.lod = lod == null ? "" : lod;
    }

    /** How many blocks from the listener the cheaper definition takes over. */
    public double lodDistance() {
        return lodDistance;
    }

    public void setLodDistance(double lodDistance) {
        this.lodDistance = Math.max(0, lodDistance);
    }

    /** Whether music slurs overlapping notes into one. See {@link SoundGraph#legato}. */
    public boolean legato() {
        return legato;
    }

    public void setLegato(boolean legato) {
        this.legato = legato;
    }

    /** Whether a node is another definition used as one node. */
    public boolean isEmbed(CircuitNode node) {
        return node.type.equals(EMBED);
    }

    /** The id of the definition an embed node plays. */
    public String embedGraph(CircuitNode node) {
        return node.text(GRAPH, "");
    }

    /** Points an embed node at another definition and removes links to ports it no longer has. */
    public void setEmbedGraph(CircuitNode node, String id) {
        node.set(GRAPH, id);
        List<String> inputs = embedInputs(resolver, node);
        graph.links.removeIf(link -> link.to == node.id && !inputs.contains(link.input));
    }

    /** The names of an embed node's inputs. */
    public List<String> embedInputNames(CircuitNode node) {
        return embedInputs(resolver, node);
    }

    /** The value set on an embed node's input, or that input's default. */
    public double embedValue(CircuitNode node, String input) {
        SoundGraph child = resolver == null ? null : resolver.apply(embedGraph(node));
        double fallback = 0;
        if (child != null && child.inputs() != null && child.inputs().has(input)) {
            DataObject declared = child.inputs().getObject(input);
            fallback = declared.getDouble("default", declared.getDouble("min", 0));
        }
        return node.number(EMBED_VALUE + input, fallback);
    }

    public void setEmbedValue(CircuitNode node, String input, double value) {
        node.set(EMBED_VALUE + input, value);
    }

    /** How many seconds the sound keeps playing after it is released. */
    public double tail() {
        return tail;
    }

    public void setTail(double tail) {
        this.tail = Math.max(0, tail);
    }

    /**
     * The settings of a node that have no port, as an object. A node with none yet gets the defaults its type needs.
     */
    public DataNode params(int node) {
        DataNode existing = params.get(node);
        if (existing != null) {
            return existing;
        }
        CircuitNode graphNode = graph.node(node);
        DataNode created = graphNode == null ? DataNode.object() : defaultParams(graphNode.type);
        params.put(node, created);
        return created;
    }

    /** Replaces the settings of a node. */
    public void setParams(int node, DataNode value) {
        params.put(node, value.copy());
    }

    /** Whether a node's type has settings beyond its ports. */
    public boolean hasParams(CircuitNode node) {
        SoundNodeType type = registry.get(node.type);
        return type != null && !type.params().isEmpty();
    }

    private static DataNode defaultParams(String type) {
        DataNode result = DataNode.object();
        if (type.equals("empiric:modal")) {
            DataNode mode = DataNode.object();
            mode.put("frequency", DataNode.of(440.0));
            mode.put("decay", DataNode.of(0.5));
            mode.put("gain", DataNode.of(1.0));
            result.put("modes", DataNode.array(List.of(mode)));
        } else if (type.equals("empiric:envelope")) {
            DataNode rise = DataNode.array(List.of(DataNode.of(0.005), DataNode.of(1.0)));
            DataNode fall = DataNode.array(List.of(DataNode.of(0.2), DataNode.of(0.0)));
            result.put("points", DataNode.array(List.of(rise, fall)));
        }
        return result;
    }

    /**
     * Converts the current graph back to a definition. Nodes without a name are given one.
     *
     * @throws DataException if input names are invalid or the output comes from an input
     */
    public SoundGraph toGraph() {
        DataNode inputs = DataNode.object();
        DataNode nodes = DataNode.object();
        Set<String> names = new HashSet<>();
        String output = "";
        List<CircuitNode> ordered = new ArrayList<>(graph.nodes);
        for (CircuitNode node : ordered) {
            if (node.type.equals(INPUT)) {
                writeInput(node, inputs);
            } else if (!node.type.equals(GATE) && !node.type.equals(OUTPUT)) {
                claimName(node, names);
            }
        }
        for (CircuitNode node : ordered) {
            if (node.type.equals(OUTPUT)) {
                CircuitLink link = graph.linkInto(node.id, IN);
                if (link != null) {
                    output = reference(link);
                    if (output.startsWith("$")) {
                        throw new DataException("The output needs a node between it and an input");
                    }
                }
            } else if (!node.type.equals(INPUT) && !node.type.equals(GATE)) {
                nodes.put(node.text(NAME, ""), writeNode(node));
            }
        }
        return new SoundGraph(DataObject.of(inputs), DataObject.of(nodes), output, tail, lod, lodDistance, legato);
    }

    private static void writeInput(CircuitNode node, DataNode inputs) {
        String name = node.text(NAME, "").trim();
        if (name.isEmpty() || name.equals("gate") || name.startsWith("$") || name.contains(".")) {
            throw new DataException("\"" + name + "\" isn't a valid input name");
        }
        if (inputs.get(name) != null) {
            throw new DataException("Two inputs are named " + name);
        }
        DataNode input = DataNode.object();
        input.put("min", DataNode.of(node.number("min", 0)));
        input.put("max", DataNode.of(node.number("max", 1)));
        input.put("default", DataNode.of(node.number("default", 0)));
        String unit = node.text("unit", "");
        if (!unit.isEmpty()) {
            input.put("unit", DataNode.of(unit));
        }
        input.put("smoothing", DataNode.of(node.number("smoothing", 0.005)));
        inputs.put(name, input);
    }

    private void claimName(CircuitNode node, Set<String> names) {
        String name = node.text(NAME, "");
        if (name.isEmpty() || names.contains(name)) {
            String base = node.type.substring(node.type.indexOf(':') + 1).replace("editor/", "").replace('/', '_');
            int suffix = node.id;
            name = base + "_" + suffix;
            while (names.contains(name)) {
                suffix++;
                name = base + "_" + suffix;
            }
            node.set(NAME, name);
        }
        names.add(name);
    }

    private DataNode writeNode(CircuitNode node) {
        if (node.type.equals(EMBED)) {
            return writeEmbed(node);
        }
        SoundNodeType type = registry.get(node.type);
        if (type == null) {
            throw new DataException("Node has unknown type " + node.type);
        }
        DataNode result = DataNode.object();
        result.put("type", DataNode.of(node.type));
        for (Map.Entry<String, DataNode> param : params(node.id).entries().entrySet()) {
            result.put(param.getKey(), param.getValue().copy());
        }
        for (String port : type.inputs()) {
            CircuitLink link = graph.linkInto(node.id, port);
            if (link != null) {
                result.put(port, DataNode.of(reference(link)));
            } else if (node.values.containsKey(port)) {
                result.put(port, DataNode.of(node.number(port, 0)));
            }
        }
        return result;
    }

    private DataNode writeEmbed(CircuitNode node) {
        DataNode result = DataNode.object();
        result.put(GRAPH, DataNode.of(node.text(GRAPH, "")));
        for (String input : embedInputs(resolver, node)) {
            CircuitLink link = graph.linkInto(node.id, input);
            if (link != null) {
                result.put(input, DataNode.of(reference(link)));
            } else if (node.values.containsKey(EMBED_VALUE + input)) {
                result.put(input, DataNode.of(node.number(EMBED_VALUE + input, 0)));
            }
        }
        return result;
    }

    private String reference(CircuitLink link) {
        CircuitNode from = graph.node(link.from);
        if (from.type.equals(GATE)) {
            return "$gate";
        }
        if (from.type.equals(INPUT)) {
            return "$" + from.text(NAME, "").trim();
        }
        String name = from.text(NAME, "");
        if (from.type.equals(EMBED)) {
            return name;
        }
        SoundNodeType type = registry.get(from.type);
        return type.outputs().getFirst().equals(link.output) ? name : name + "." + link.output;
    }
}
