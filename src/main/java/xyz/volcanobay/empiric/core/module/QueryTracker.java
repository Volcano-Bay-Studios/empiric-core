package xyz.volcanobay.empiric.core.module;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class QueryTracker {

    private final Map<String, Query> byKey = new HashMap<>();
    private final List<List<Query>> byRequired = new ArrayList<>();
    private final List<List<Query>> byWithout = new ArrayList<>();

    Query find(String key) {
        return byKey.get(key);
    }

    void add(Query query) {
        byKey.put(query.key(), query);
        for (int i = 0; i < query.requiredCount(); i++) {
            list(byRequired, query.required(i).index()).add(query);
        }
        for (int i = 0; i < query.withoutCount(); i++) {
            list(byWithout, query.without(i).index()).add(query);
        }
    }

    private static List<Query> list(List<List<Query>> lists, int index) {
        while (lists.size() <= index) {
            lists.add(null);
        }
        List<Query> list = lists.get(index);
        if (list == null) {
            list = new ArrayList<>();
            lists.set(index, list);
        }
        return list;
    }

    private static List<Query> peek(List<List<Query>> lists, int index) {
        return index < lists.size() ? lists.get(index) : null;
    }

    synchronized void installed(ModuleHolder holder, ModuleType<?, ?> type, Side side) {
        if (side == Side.NONE) {
            return;
        }
        List<Query> required = peek(byRequired, type.index());
        if (required != null) {
            for (Query query : required) {
                if (query.matches(holder)) {
                    query.index(side).put(holder, query.tuple(holder));
                }
            }
        }
        List<Query> without = peek(byWithout, type.index());
        if (without != null) {
            for (Query query : without) {
                query.index(side).remove(holder);
            }
        }
    }

    synchronized void removed(ModuleHolder holder, ModuleType<?, ?> type, Side side) {
        if (side == Side.NONE) {
            return;
        }
        List<Query> required = peek(byRequired, type.index());
        if (required != null) {
            for (Query query : required) {
                query.index(side).remove(holder);
            }
        }
        List<Query> without = peek(byWithout, type.index());
        if (without != null) {
            for (Query query : without) {
                if (query.matches(holder)) {
                    query.index(side).put(holder, query.tuple(holder));
                }
            }
        }
    }
}
