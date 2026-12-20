package xyz.volcanobay.empiric.core.module;

import xyz.volcanobay.empiric.core.data.spec.DeltaSpec;
import xyz.volcanobay.empiric.core.data.spec.ObjectSpec;

import java.util.*;

/**
 * Finds the changed entries of tracked {@code @Data(delta = true)} fields on the server. It keeps an image of every
 * entry and marks the keys that were added, changed or removed since they were last sent, so only those are synced.
 */
final class EntryWatch {

    private EntryWatch() {
    }

    static boolean applies(Module<?> module, Side side) {
        return side == Side.SERVER && module.spec().trackedDeltas().length > 0;
    }

    @SuppressWarnings("unchecked")
    static void capture(Module<?> module) {
        ObjectSpec<Object> spec = module.spec();
        module.entries = new Map[spec.synced().length];
        for (int index : spec.trackedDeltas()) {
            module.entries[index] = captureAll(spec, module.data(), index);
        }
    }

    private static Map<Object, Object> captureAll(ObjectSpec<Object> spec, Object data, int index) {
        DeltaSpec<Object> delta = spec.delta(index);
        Object value = spec.synced()[index].get(data);
        Map<Object, Object> captured = new HashMap<>();
        if (value != null) {
            for (Object key : delta.keys(value)) {
                captured.put(key, delta.captureEntry(value, key));
            }
        }
        return captured;
    }

    static void detect(ModuleSystem system, Module<?> module) {
        ObjectSpec<Object> spec = module.spec();
        Object data = module.data();
        for (int index : spec.trackedDeltas()) {
            if (module.pendingFull(index)) {
                continue;
            }
            DeltaSpec<Object> delta = spec.delta(index);
            Object value = spec.synced()[index].get(data);
            Map<Object, Object> captured = module.entries[index];
            if (value == null) {
                if (!captured.isEmpty()) {
                    for (Object key : new ArrayList<>(captured.keySet())) {
                        system.markKey(module, index, key, true);
                    }
                    captured.clear();
                }
                continue;
            }
            int present = 0;
            for (Object key : delta.keys(value)) {
                if (captured.containsKey(key)) {
                    present++;
                    if (!delta.matchesEntry(value, key, captured.get(key))) {
                        system.markKey(module, index, key, false);
                    }
                } else {
                    system.markKey(module, index, key, false);
                }
            }
            if (present < captured.size()) {
                List<Object> removed = new ArrayList<>();
                for (Object key : captured.keySet()) {
                    if (delta.entry(value, key) == null) {
                        removed.add(key);
                    }
                }
                for (Object key : removed) {
                    system.markKey(module, index, key, true);
                }
            }
        }
    }

    static void received(Module<?> module, BitSet fields) {
        if (module.entries == null) {
            return;
        }
        ObjectSpec<Object> spec = module.spec();
        for (int index : spec.trackedDeltas()) {
            if (fields.get(index)) {
                module.entries[index] = captureAll(spec, module.data(), index);
            }
        }
    }

    /**
     * Updates the images of the delta fields among {@code sent} to what was just sent. Runs before the pending entries
     * are cleared.
     */
    static void sent(Module<?> module, BitSet sent) {
        if (module.entries == null) {
            return;
        }
        ObjectSpec<Object> spec = module.spec();
        Object data = module.data();
        for (int index : spec.trackedDeltas()) {
            if (!sent.get(index)) {
                continue;
            }
            Module.Pending pending = module.pending == null ? null : module.pending[index];
            if (pending == null || pending.full) {
                module.entries[index] = captureAll(spec, data, index);
                continue;
            }
            DeltaSpec<Object> delta = spec.delta(index);
            Object value = spec.synced()[index].get(data);
            Map<Object, Object> captured = module.entries[index];
            for (Object key : pending.removed) {
                captured.remove(key);
            }
            for (Object key : pending.changed) {
                if (delta.entry(value, key) == null) {
                    captured.remove(key);
                } else {
                    captured.put(key, delta.captureEntry(value, key));
                }
            }
        }
    }
}
