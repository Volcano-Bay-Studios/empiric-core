package xyz.volcanobay.empiric.core.ui.graph;

import xyz.volcanobay.empiric.core.circuit.CircuitNode;
import xyz.volcanobay.empiric.core.circuit.CircuitPort;
import xyz.volcanobay.empiric.core.circuit.NodeType;
import xyz.volcanobay.empiric.core.ui.Widget;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * What a kind of node looks like and connects to: a title, ports on either side, a header colour key, and optionally a
 * body of widgets for its settings, built against {@link NodeContext}.
 */
public final class GraphNodeType {

    public static final String ANCHOR_ID = "empiric:anchor";
    public static final GraphNodeType ANCHOR = GraphNodeType.of(ANCHOR_ID)
            .title("Anchor")
            .category("Anchor")
            .description("A point to organize links. Drag a link onto empty space to make one, drag it to move it, shift-drag from it to continue a link")
            .input("in", CircuitPort.ANY)
            .output("out", CircuitPort.ANY)
            .anchor();

    private final NodeType node;
    private boolean anchor;
    private String title;
    private String category = "Nodes";
    private String color = "accent";
    private String description = "";
    private String icon = "";
    private int width = 80;
    private Function<CircuitNode, String> label;
    private Function<NodeContext, Widget> body;
    private final Map<String, Function<NodeContext, Widget>> portWidgets = new LinkedHashMap<>();

    private GraphNodeType(NodeType node) {
        this.node = node;
        this.title = node.id();
    }

    public static GraphNodeType of(String id) {
        return new GraphNodeType(NodeType.of(id));
    }

    /**
     * Shows an existing node type, such as one made from a {@code @Node} method.
     */
    public static GraphNodeType of(NodeType node) {
        return new GraphNodeType(node);
    }

    /**
     * The ports and evaluator behind this entry.
     */
    public NodeType node() {
        return node;
    }

    public GraphNodeType title(String title) {
        this.title = title;
        return this;
    }

    /**
     * Text from a node's settings that the header shows after the title, such as the field a node reads. Nothing is
     * shown while it is null or blank.
     */
    public GraphNodeType label(Function<CircuitNode, String> label) {
        this.label = label;
        return this;
    }

    /**
     * The header text for a node, the title plus its label if it has one.
     */
    public String headerText(CircuitNode node) {
        String text = node == null || label == null ? null : label.apply(node);
        return text == null || text.isBlank() ? title : title + ": " + text;
    }

    /**
     * What the node does, shown as its hint in the picker and by inspectors.
     */
    public GraphNodeType description(String description) {
        this.description = description;
        return this;
    }

    /**
     * A short symbol drawn in the header and picker, instead of the category's.
     */
    public GraphNodeType icon(String icon) {
        this.icon = icon;
        return this;
    }

    public String icon() {
        return icon;
    }

    public String description() {
        return description;
    }

    public GraphNodeType category(String category) {
        this.category = category;
        return this;
    }

    /**
     * A theme colour key for the header.
     */
    public GraphNodeType color(String color) {
        this.color = color;
        return this;
    }

    /**
     * Marks the type as a bare link point: no header or body, one input and one output at the same spot, and kept out
     * of pickers.
     */
    GraphNodeType anchor() {
        this.anchor = true;
        return this;
    }

    public boolean isAnchor() {
        return anchor;
    }

    public GraphNodeType width(int width) {
        this.width = width;
        return this;
    }

    public GraphNodeType input(String id, String kind) {
        node.input(id, kind);
        return this;
    }

    /**
     * An input that exists only while the node's {@code toggle} setting is on.
     */
    public GraphNodeType optionalInput(String id, String label, String kind, String toggle) {
        node.optionalInput(id, label, kind, toggle);
        return this;
    }

    /**
     * Makes this type's inputs depend on each node's settings.
     *
     * @param kind the kind of every such port
     * @param ports the inputs a node has right now
     */
    public GraphNodeType dynamicInputs(String kind, Function<CircuitNode, List<CircuitPort>> ports) {
        node.dynamicInputs(kind, ports);
        return this;
    }

    /**
     * Makes this type's outputs depend on each node's settings.
     */
    public GraphNodeType dynamicOutputs(String kind, Function<CircuitNode, List<CircuitPort>> ports) {
        node.dynamicOutputs(kind, ports);
        return this;
    }

    public List<CircuitPort> inputs(CircuitNode circuitNode) {
        return node.inputs(circuitNode);
    }

    public List<CircuitPort> outputs(CircuitNode circuitNode) {
        return node.outputs(circuitNode);
    }

    public GraphNodeType output(String id, String kind) {
        node.output(id, kind);
        return this;
    }

    public GraphNodeType body(Function<NodeContext, Widget> body) {
        this.body = body;
        return this;
    }

    /**
     * A widget that sits on the same row as a port, opposite its label, such as a toggle for that port.
     */
    public GraphNodeType portWidget(String port, Function<NodeContext, Widget> widget) {
        portWidgets.put(port, widget);
        return this;
    }

    public Map<String, Widget> createPortWidgets(NodeContext context) {
        Map<String, Widget> made = new LinkedHashMap<>();
        portWidgets.forEach((port, widget) -> made.put(port, widget.apply(context)));
        return made;
    }

    public String id() {
        return node.id();
    }

    public String title() {
        return title;
    }

    public String category() {
        return category;
    }

    public String color() {
        return color;
    }

    public int width() {
        return width;
    }

    public List<CircuitPort> inputs() {
        return node.inputs();
    }

    public List<CircuitPort> outputs() {
        return node.outputs();
    }

    public CircuitPort input(String id) {
        return node.input(id);
    }

    public CircuitPort output(String id) {
        return node.output(id);
    }

    public Widget createBody(NodeContext context) {
        return body == null ? null : body.apply(context);
    }
}
