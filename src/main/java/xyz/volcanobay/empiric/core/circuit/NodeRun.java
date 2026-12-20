package xyz.volcanobay.empiric.core.circuit;

import java.util.Map;

/**
 * The view one node gets of the run it is part of. Inputs are read when the node asks for them, and outputs set here go
 * to the nodes linked downstream.
 */
public interface NodeRun {

    CircuitNode node();

    Object prepared();

    /**
     * True if the run reached this node from its seeds. A node read by an active node without being reached itself is
     * evaluated passively, and must not change anything.
     */
    boolean isActive();

    /**
     * The event this run started on, or null.
     */
    String event();

    boolean isTick();

    /**
     * True in a frame pass, which a host that draws runs every rendered frame. Only nodes that run
     * {@linkplain NodeEvaluator#everyFrame every frame} are reached, and nothing they do changes state or the world.
     */
    boolean isFrame();

    Object input(String port);

    boolean bool(String port);

    double number(String port, double fallback);

    String text(String port, String fallback);

    boolean pulsed(String port);

    void output(String port, Object value);

    void pulse(String port);

    /**
     * A key for this node that is unique on its host, including the {@code call} nodes it is nested in. Node state is
     * saved under it, and host-side things that belong to one node, such as a light, can use it too.
     */
    String key();

    String state();

    void setState(String state);

    /**
     * Runs a change to the world. In a parallel wave it is queued and applied on the main thread after the wave, in the
     * order it was asked for. Outside a wave it runs at once.
     */
    void later(Runnable change);

    /**
     * Runs an inner circuit with this node's host, feeding its {@code inputs} node and returning what reached its
     * {@code outputs} node. Inner node state is kept under this node.
     */
    Map<String, Object> call(CompiledCircuit inner, Map<String, Object> inputs);
}
