package xyz.volcanobay.empiric.core.sound.editor;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Undo and redo stacks of saved states. The oldest states are dropped past a limit.
 *
 * @param <T> the saved state
 */
public final class SoundEditHistory<T> {

    private final int limit;
    private final Deque<T> undo = new ArrayDeque<>();
    private final Deque<T> redo = new ArrayDeque<>();

    /** @param limit how many undo steps are kept */
    public SoundEditHistory(int limit) {
        this.limit = limit;
    }

    /** Remembers the state from before an edit and forgets anything that could be redone. */
    public void record(T previous) {
        undo.push(previous);
        redo.clear();
        while (undo.size() > limit) {
            undo.removeLast();
        }
    }

    /**
     * Steps back.
     *
     * @param current the state now, which becomes redoable
     * @return the state to go back to, or null if there is none
     */
    public T undo(T current) {
        if (undo.isEmpty()) {
            return null;
        }
        redo.push(current);
        return undo.pop();
    }

    /**
     * Steps forward again.
     *
     * @param current the state now, which becomes undoable
     * @return the state to go to, or null if there is none
     */
    public T redo(T current) {
        if (redo.isEmpty()) {
            return null;
        }
        undo.push(current);
        return redo.pop();
    }

    /** Forgets every state. */
    public void clear() {
        undo.clear();
        redo.clear();
    }
}
