package xyz.volcanobay.empiric.core.entry;

import xyz.volcanobay.empiric.core.data.SpecRegistry;
import xyz.volcanobay.empiric.core.data.schema.Schema;
import xyz.volcanobay.empiric.core.data.tree.DataNode;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * A data entry type whose entries attach to things, picked by one or more {@link DataTarget}s. Each entry lists what it
 * covers under the keys of the targets and may set {@code "priority"} (default 0). An entry can list several target
 * keys and then applies to each of them. An entry that lists none of them is skipped with a warning.
 *
 * <p>When several entries match a candidate, the highest priority wins, then the most specific selector (exact id, then
 * tag, then wildcard), then the lowest entry id. A lookup that matches nothing gives the type's defaults. Rules are
 * rebuilt on every load, which also drops cached lookups.
 */
public class TargetedDataType<T> extends DataEntryType<T> {

    public static final String PRIORITY = "priority";

    private static final Object NONE = new Object();
    private static final Set<TargetedDataType<?>> BOUND = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    private final Map<String, DataTarget<?>> targets = new LinkedHashMap<>();
    private volatile Map<String, Rules> rules = Map.of();
    private volatile Predicate<T> standalone = value -> false;

    public TargetedDataType(String id, Class<T> type, Supplier<T> defaults, DataTarget<?>... targets) {
        super(id, type, defaults, reservedKeys(targets));
        for (DataTarget<?> target : targets) {
            this.targets.put(target.key(), target);
            describeKey(target.key(), "The " + target.key().replace('_', ' ') + " this entry applies to", context -> new Schema.ListOf(target.describe(), true));
        }
        describeKey(PRIORITY, "Wins over entries with a lower priority that apply to the same thing", context -> Schema.INT);
        onReload(this::rebuild);
    }

    /**
     * Like the other constructor, with defaults made from the type itself as in
     * {@link DataEntryType#DataEntryType(String, Class, String...)}.
     */
    public TargetedDataType(String id, Class<T> type, DataTarget<?>... targets) {
        this(id, type, null, targets);
    }

    private static String[] reservedKeys(DataTarget<?>[] targets) {
        String[] keys = new String[targets.length + 1];
        for (int i = 0; i < targets.length; i++) {
            keys[i] = targets[i].key();
        }
        keys[targets.length] = PRIORITY;
        return keys;
    }

    /**
     * Drops the cached lookups of every registered targeted type. Call it when something a selector reads changes
     * without a data reload, such as tags.
     */
    public static void clearAllCaches() {
        List<TargetedDataType<?>> types;
        synchronized (BOUND) {
            types = new ArrayList<>(BOUND);
        }
        for (TargetedDataType<?> type : types) {
            type.clearCaches();
        }
    }

    @Override
    void bind(SpecRegistry specs, int index) {
        super.bind(specs, index);
        BOUND.add(this);
    }

    public List<DataTarget<?>> targets() {
        return List.copyOf(targets.values());
    }

    public boolean hasTarget(DataTarget<?> target) {
        return targets.containsKey(target.key());
    }

    /**
     * Marks entries that are fine without targets, so they don't warn. They still match nothing.
     */
    public void standalone(Predicate<T> standalone) {
        this.standalone = standalone;
    }

    public void clearCaches() {
        for (Rules each : rules.values()) {
            each.cache.clear();
        }
    }

    /**
     * The value of the entry that wins for the candidate, or the type's defaults.
     *
     * @throws IllegalArgumentException if this type doesn't declare the target
     */
    public <C> T get(DataTarget<C> target, C candidate) {
        T value = find(target, candidate);
        return value == null ? defaultValue() : value;
    }

    /**
     * The value of the entry that wins for the candidate, or null.
     *
     * @throws IllegalArgumentException if this type doesn't declare the target
     */
    public <C> T find(DataTarget<C> target, C candidate) {
        DataEntry<T> entry = findEntry(target, candidate);
        return entry == null ? null : entry.value();
    }

    /**
     * The entry that wins for the candidate, or null.
     *
     * @throws IllegalArgumentException if this type doesn't declare the target
     */
    @SuppressWarnings("unchecked")
    public <C> DataEntry<T> findEntry(DataTarget<C> target, C candidate) {
        Rules found = rules.get(target.key());
        if (found == null) {
            if (!targets.containsKey(target.key())) {
                throw new IllegalArgumentException("Data entry type " + id() + " doesn't declare the target " + target.key());
            }
            return null;
        }
        if (!found.cacheable) {
            return found.match(candidate);
        }
        Object cached = found.cache.computeIfAbsent(candidate, key -> {
            DataEntry<T> entry = found.match(key);
            return entry == null ? NONE : entry;
        });
        return cached == NONE ? null : (DataEntry<T>) cached;
    }

    private void rebuild() {
        Map<String, List<Rule>> built = new HashMap<>();
        for (DataEntry<T> entry : entries()) {
            DataNode extras = entry.extras();
            int priority = priorityOf(entry);
            boolean listed = false;
            for (DataTarget<?> target : targets.values()) {
                DataNode selectors = extras.get(target.key());
                if (selectors == null) {
                    continue;
                }
                listed = true;
                List<? extends DataTarget.Selector<?>> compiled;
                try {
                    compiled = target.compile(id(), entry.id(), selectors, this::warn);
                } catch (RuntimeException e) {
                    warn(id() + " entry " + entry.id() + " has an invalid " + target.key() + " list: " + e.getMessage());
                    continue;
                }
                for (DataTarget.Selector<?> selector : compiled) {
                    built.computeIfAbsent(target.key(), key -> new ArrayList<>()).add(new Rule(selector, priority, entry));
                }
            }
            if (!listed && !standalone.test(entry.value())) {
                warn(id() + " entry " + entry.id() + " doesn't list any of " + targets.keySet());
            }
        }
        Map<String, Rules> compiled = new HashMap<>();
        for (DataTarget<?> target : targets.values()) {
            List<Rule> list = built.getOrDefault(target.key(), new ArrayList<>());
            list.sort(Comparator.comparingInt((Rule rule) -> rule.priority).reversed()
                    .thenComparing(Comparator.comparingInt((Rule rule) -> rule.selector.specificity()).reversed())
                    .thenComparing(rule -> rule.entry.id()));
            compiled.put(target.key(), new Rules(target, list));
        }
        rules = compiled;
    }

    private int priorityOf(DataEntry<T> entry) {
        DataNode priority = entry.extras().get(PRIORITY);
        if (priority == null) {
            return 0;
        }
        try {
            return priority.asNumber().intValue();
        } catch (RuntimeException e) {
            warn(id() + " entry " + entry.id() + " has an invalid priority: " + e.getMessage());
            return 0;
        }
    }

    /**
     * Reports a problem with an entry. Subclasses route this to their own logger.
     */
    protected void warn(String message) {
        System.getLogger(TargetedDataType.class.getName()).log(System.Logger.Level.WARNING, message);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private final class Rules {

        private final DataTarget target;
        private final boolean cacheable;
        private final Map<Object, Rule> indexed = new HashMap<>();
        private final List<Rule> scanned = new ArrayList<>();
        private final Map<Object, Object> cache = new ConcurrentHashMap<>();

        private Rules(DataTarget<?> target, List<Rule> sorted) {
            this.target = target;
            this.cacheable = target.cacheable();
            for (int order = 0; order < sorted.size(); order++) {
                Rule rule = sorted.get(order);
                rule.order = order;
                Set<Object> keys = rule.selector.exactKeys();
                if (keys == null) {
                    scanned.add(rule);
                    continue;
                }
                for (Object key : keys) {
                    indexed.putIfAbsent(key, rule);
                }
            }
        }

        private DataEntry<T> match(Object candidate) {
            Rule best = null;
            if (!indexed.isEmpty()) {
                Object key = target.keyOf(candidate);
                if (key != null) {
                    best = indexed.get(key);
                }
            }
            for (Rule rule : scanned) {
                if (best != null && rule.order > best.order) {
                    break;
                }
                if (((DataTarget.Selector) rule.selector).matches(candidate)) {
                    best = rule;
                    break;
                }
            }
            return best == null ? null : best.entry;
        }
    }

    private final class Rule {

        private final DataTarget.Selector<?> selector;
        private final int priority;
        private final DataEntry<T> entry;
        private int order;

        private Rule(DataTarget.Selector<?> selector, int priority, DataEntry<T> entry) {
            this.selector = selector;
            this.priority = priority;
            this.entry = entry;
        }
    }
}
