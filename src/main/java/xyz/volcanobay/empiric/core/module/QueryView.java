package xyz.volcanobay.empiric.core.module;

import java.util.Arrays;
import java.util.function.Consumer;

/**
 * A {@link Query} on one side. Each tuple lists the modules in the order of the query's required types.
 */
public final class QueryView {

    private final Query query;
    private final Side side;

    QueryView(Query query, Side side) {
        this.query = query;
        this.side = side;
    }

    public int size() {
        return query.index(side).size();
    }

    /**
     * Calls the action for every tuple. The tuples are copied first, so the action may attach and detach modules.
     */
    public void forEach(Consumer<Module<?>[]> action) {
        QueryIndex index = query.index(side);
        Module<?>[][] copy = Arrays.copyOf(index.tuples(), index.size());
        for (Module<?>[] tuple : copy) {
            action.accept(tuple);
        }
    }
}
