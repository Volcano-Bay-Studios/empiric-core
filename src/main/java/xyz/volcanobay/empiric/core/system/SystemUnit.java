package xyz.volcanobay.empiric.core.system;

import xyz.volcanobay.empiric.core.module.Module;
import xyz.volcanobay.empiric.core.module.Query;
import xyz.volcanobay.empiric.core.module.Side;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * One scheduled {@link Execute} method on one side.
 */
public final class SystemUnit {

    private final SystemScheduler scheduler;
    private final UnitTemplate template;
    private final Query query;
    private final String systemId;
    private final String group;
    private final String phase;
    private final Side side;
    private final boolean parallel;
    private final int registration;
    private final AtomicLong runNanos = new AtomicLong();
    private int wave;
    private long lastNanos;
    private long averageNanos;
    private long runs;

    SystemUnit(SystemScheduler scheduler, UnitTemplate template, Query query, String systemId, String group, String phase, Side side, int registration) {
        this.scheduler = scheduler;
        this.template = template;
        this.query = query;
        this.systemId = systemId;
        this.group = group;
        this.phase = phase;
        this.side = side;
        this.parallel = template.pinReasons.isEmpty();
        this.registration = registration;
    }

    /**
     * The system id and the method name, as {@code system#method}.
     */
    public String id() {
        return template.id;
    }

    public String systemId() {
        return systemId;
    }

    public String group() {
        return group;
    }

    public String phase() {
        return phase;
    }

    public Side side() {
        return side;
    }

    public int wave() {
        return wave;
    }

    /**
     * Whether the unit may run on worker threads. False means it is pinned to the main thread.
     */
    public boolean isParallel() {
        return parallel;
    }

    public List<String> pinReasons() {
        return List.copyOf(template.pinReasons);
    }

    public int querySize() {
        return query == null ? 0 : query.index(side).size();
    }

    SystemScheduler scheduler() {
        return scheduler;
    }

    UnitTemplate template() {
        return template;
    }

    Query query() {
        return query;
    }

    int registration() {
        return registration;
    }

    void wave(int wave) {
        this.wave = wave;
    }

    boolean writes(int typeIndex) {
        return template.writes.get(typeIndex);
    }

    boolean conflictsWith(SystemUnit other) {
        UnitTemplate a = template;
        UnitTemplate b = other.template;
        if (a.writes.intersects(b.writes) || a.writes.intersects(b.reads) || a.reads.intersects(b.writes)) {
            return true;
        }
        return overlaps(a.resourceWrites, b.resourceWrites) || overlaps(a.resourceWrites, b.resourceReads) || overlaps(a.resourceReads, b.resourceWrites);
    }

    private static boolean overlaps(Collection<Class<?>> first, Collection<Class<?>> second) {
        for (Class<?> a : first) {
            for (Class<?> b : second) {
                if (a.isAssignableFrom(b) || b.isAssignableFrom(a)) {
                    return true;
                }
            }
        }
        return false;
    }

    void execute(Module<?>[][] tuples, int from, int to, Object[] constants, CommandBuffer buffer) {
        UnitTemplate unit = template;
        Object[] args = constants.clone();
        UnitTemplate.Kind[] kinds = unit.kinds;
        int[] positions = unit.positions;
        if (buffer != null) {
            for (int i = 0; i < kinds.length; i++) {
                if (kinds[i] == UnitTemplate.Kind.BUFFER) {
                    args[i] = buffer;
                }
            }
        }
        long start = System.nanoTime();
        SystemUnit previous = SystemScheduler.enter(this);
        try {
            if (query == null) {
                unit.invoker.invoke(args);
                return;
            }
            boolean check = !parallel;
            for (int t = from; t < to; t++) {
                Module<?>[] tuple = tuples[t];
                if (check && !attached(tuple)) {
                    continue;
                }
                for (int i = 0; i < kinds.length; i++) {
                    if (kinds[i] == UnitTemplate.Kind.MODULE) {
                        args[i] = tuple[positions[i]];
                    } else if (kinds[i] == UnitTemplate.Kind.ATTACHMENT) {
                        args[i] = tuple[0].attachment();
                    }
                }
                unit.invoker.invoke(args);
            }
        } finally {
            SystemScheduler.leave(previous);
            runNanos.addAndGet(System.nanoTime() - start);
        }
    }

    private static boolean attached(Module<?>[] tuple) {
        for (Module<?> module : tuple) {
            if (!module.isAttached()) {
                return false;
            }
        }
        return true;
    }

    void finishRun() {
        lastNanos = runNanos.getAndSet(0);
        runs++;
        averageNanos += (lastNanos - averageNanos) / runs;
    }

    UnitInfo info(List<String> typeIds) {
        return new UnitInfo(template.id, group, phase, wave, parallel, pinReasons(), idsOf(template.reads, typeIds), idsOf(template.writes, typeIds), querySize(), lastNanos, averageNanos);
    }

    private static List<String> idsOf(BitSet set, List<String> typeIds) {
        List<String> ids = new ArrayList<>();
        for (int i = set.nextSetBit(0); i >= 0; i = set.nextSetBit(i + 1)) {
            ids.add(typeIds.get(i));
        }
        return ids;
    }
}
