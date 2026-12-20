package xyz.volcanobay.empiric.core.module;

import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;

import java.util.Arrays;

/**
 * The tuples of one {@link Query} on one side, packed in a dense array. Removing swaps the last tuple into the hole, so
 * the order is not stable. The array only changes when modules are attached or detached, which systems do through
 * a command buffer while they run.
 */
public final class QueryIndex {

    private static final Module<?>[][] EMPTY = new Module<?>[0][];

    private final Reference2IntOpenHashMap<ModuleHolder> positions = new Reference2IntOpenHashMap<>();
    private Module<?>[][] tuples = EMPTY;
    private int size;

    QueryIndex() {
        positions.defaultReturnValue(-1);
    }

    /**
     * The backing array. Only the first {@link #size()} entries are tuples, and each lists its modules in the order of
     * the query's required types. Don't modify it.
     */
    public Module<?>[][] tuples() {
        return tuples;
    }

    public int size() {
        return size;
    }

    void put(ModuleHolder holder, Module<?>[] tuple) {
        int existing = positions.getInt(holder);
        if (existing >= 0) {
            tuples[existing] = tuple;
            return;
        }
        if (size == tuples.length) {
            tuples = Arrays.copyOf(tuples, Math.max(16, size * 2));
        }
        positions.put(holder, size);
        tuples[size++] = tuple;
    }

    void remove(ModuleHolder holder) {
        int index = positions.removeInt(holder);
        if (index < 0) {
            return;
        }
        int last = --size;
        Module<?>[] moved = tuples[last];
        tuples[last] = null;
        if (index != last) {
            tuples[index] = moved;
            positions.put(moved[0].attachment.modules(), index);
        }
    }

    boolean contains(ModuleHolder holder) {
        return positions.containsKey(holder);
    }
}
