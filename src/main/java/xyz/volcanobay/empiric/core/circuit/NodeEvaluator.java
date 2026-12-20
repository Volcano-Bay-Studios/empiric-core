package xyz.volcanobay.empiric.core.circuit;

import java.util.List;

/**
 * What a node type does when a run reaches it. Evaluators are shared by every node of the type, so per-node data lives
 * in what {@link #prepare} returns and per-host data in {@link NodeRun#state()}.
 */
public interface NodeEvaluator {

    /**
     * Checks a node's settings once when the circuit is compiled and returns whatever the evaluator wants back in
     * {@link NodeRun#prepared()}. Problems are added as text and stop the circuit from compiling.
     */
    default Object prepare(CircuitNode node, List<String> problems) {
        return null;
    }

    void evaluate(NodeRun run);

    /**
     * True if the node remembers something between runs in {@link NodeRun#state()}.
     */
    default boolean isStateful() {
        return false;
    }

    /**
     * True if the node's outputs come from its remembered state, so a loop through it is allowed.
     */
    default boolean isMemory() {
        return false;
    }

    /**
     * True if the node wants to run on ticks while {@link #awake} says so.
     */
    default boolean ticks() {
        return false;
    }

    default boolean awake(String state) {
        return true;
    }

    /**
     * True if the node also runs in frame passes, for what has to follow the rendered frame, such as a light. See
     * {@link NodeRun#isFrame}.
     */
    default boolean everyFrame() {
        return false;
    }

    /**
     * True if the node reads or changes things that are only safe on the host's main thread, such as Minecraft blocks.
     * A circuit with such a node runs on the main thread instead of a worker.
     */
    default boolean mainThread() {
        return false;
    }

    /**
     * A key the host watches for this node, such as a field, so that a change to it runs the node again.
     */
    default Object watched(Object prepared) {
        return null;
    }

    /**
     * The event name this node starts on, if any.
     */
    default String watchedEvent(Object prepared) {
        return null;
    }
}
