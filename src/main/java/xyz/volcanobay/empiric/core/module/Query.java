package xyz.volcanobay.empiric.core.module;

import java.util.*;

/**
 * A cached set of tuples, one per module holder that has all the required module types and none of the excluded ones.
 * Create queries through {@link ModuleSystem#query(List, List)}.
 */
public final class Query {

    private final ModuleType<?, ?>[] required;
    private final ModuleType<?, ?>[] without;
    private final BitSet requiredSet = new BitSet();
    private final BitSet withoutSet = new BitSet();
    private final QueryIndex[] indexes = {new QueryIndex(), new QueryIndex()};
    private final String key;

    Query(List<ModuleType<?, ?>> required, List<ModuleType<?, ?>> without) {
        this.required = required.toArray(new ModuleType<?, ?>[0]);
        this.without = without.toArray(new ModuleType<?, ?>[0]);
        StringBuilder text = new StringBuilder();
        Set<ModuleType<?, ?>> seen = new HashSet<>();
        for (ModuleType<?, ?> type : this.required) {
            if (!seen.add(type)) {
                throw new IllegalArgumentException("A query lists " + type.id() + " twice");
            }
            requiredSet.set(type.index());
            text.append(type.index()).append(',');
        }
        text.append('|');
        for (ModuleType<?, ?> type : this.without) {
            if (seen.contains(type)) {
                throw new IllegalArgumentException("A query both requires and excludes " + type.id());
            }
            withoutSet.set(type.index());
        }
        List<Integer> excluded = new ArrayList<>();
        for (int i = withoutSet.nextSetBit(0); i >= 0; i = withoutSet.nextSetBit(i + 1)) {
            excluded.add(i);
        }
        text.append(excluded);
        this.key = text.toString();
    }

    String key() {
        return key;
    }

    public int requiredCount() {
        return required.length;
    }

    public ModuleType<?, ?> required(int position) {
        return required[position];
    }

    public int withoutCount() {
        return without.length;
    }

    public ModuleType<?, ?> without(int position) {
        return without[position];
    }

    public boolean requires(ModuleType<?, ?> type) {
        return requiredSet.get(type.index());
    }

    public boolean excludes(ModuleType<?, ?> type) {
        return withoutSet.get(type.index());
    }

    public QueryIndex index(Side side) {
        if (side == Side.NONE) {
            throw new IllegalArgumentException("Queries have no tuples on side NONE");
        }
        return indexes[side.ordinal()];
    }

    boolean matches(ModuleHolder holder) {
        for (ModuleType<?, ?> type : required) {
            if (!holder.has(type)) {
                return false;
            }
        }
        for (ModuleType<?, ?> type : without) {
            if (holder.has(type)) {
                return false;
            }
        }
        return true;
    }

    Module<?>[] tuple(ModuleHolder holder) {
        Module<?>[] tuple = new Module<?>[required.length];
        for (int i = 0; i < required.length; i++) {
            tuple[i] = holder.get(required[i]);
        }
        return tuple;
    }
}
