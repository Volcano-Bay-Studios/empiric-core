package xyz.volcanobay.empiric.core.module;

import xyz.volcanobay.empiric.core.attachment.Attachment;
import xyz.volcanobay.empiric.core.attachment.AttachmentType;
import xyz.volcanobay.empiric.core.data.DataBuffer;
import xyz.volcanobay.empiric.core.data.DataContext;
import xyz.volcanobay.empiric.core.data.DataException;
import xyz.volcanobay.empiric.core.data.spec.ObjectSpec;
import xyz.volcanobay.empiric.core.system.SystemScheduler;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.function.Predicate;

final class ModuleSync {

    private final ModuleSystem system;
    private final List<AttachmentType<?, ?>> attachmentTypes;
    private final List<ModuleType<?, ?>> types;
    private final List<BehaviorKey<?>> behaviors;

    ModuleSync(ModuleSystem system, List<AttachmentType<?, ?>> attachmentTypes, List<ModuleType<?, ?>> types, List<BehaviorKey<?>> behaviors) {
        this.system = system;
        this.attachmentTypes = attachmentTypes;
        this.types = types;
        this.behaviors = behaviors;
    }

    void markDirty(Module<?> module, int index) {
        SystemScheduler.guardMark(module);
        if (!module.attached || !module.type.synced) {
            return;
        }
        ModuleSystem.SideState state = system.state(module.attachment.side());
        if (state == null) {
            return;
        }
        if (SystemScheduler.isRunning()) {
            synchronized (state) {
                markDirty(state, module, index);
            }
        } else {
            markDirty(state, module, index);
        }
    }

    private void markDirty(ModuleSystem.SideState state, Module<?> module, int index) {
        if (module.dirty == null) {
            module.dirty = new BitSet();
        }
        ObjectSpec<Object> spec = module.spec();
        if (index < 0) {
            module.dirty.set(0, spec.synced().length);
            for (int i = 0; i < spec.synced().length; i++) {
                if (spec.isDelta(i)) {
                    pending(module, i).full = true;
                }
            }
        } else {
            module.dirty.set(index);
            if (spec.isDelta(index)) {
                pending(module, index).full = true;
            }
        }
        queue(state, module);
    }

    void markKey(Module<?> module, int index, Object key, boolean removed) {
        SystemScheduler.guardMark(module);
        if (!module.spec().isDelta(index)) {
            throw new DataException(module.spec().synced()[index].layout().describe() + " isn't a @Data(delta = true) field");
        }
        if (!module.attached || !module.type.synced) {
            return;
        }
        ModuleSystem.SideState state = system.state(module.attachment.side());
        if (state == null) {
            return;
        }
        if (SystemScheduler.isRunning()) {
            synchronized (state) {
                markKey(state, module, index, key, removed);
            }
        } else {
            markKey(state, module, index, key, removed);
        }
    }

    private void markKey(ModuleSystem.SideState state, Module<?> module, int index, Object key, boolean removed) {
        Module.Pending pending = pending(module, index);
        if (!pending.full) {
            if (removed) {
                pending.changed.remove(key);
                pending.removed.add(key);
            } else {
                pending.removed.remove(key);
                pending.changed.add(key);
            }
        }
        if (module.dirty == null) {
            module.dirty = new BitSet();
        }
        module.dirty.set(index);
        queue(state, module);
    }

    private static Module.Pending pending(Module<?> module, int index) {
        if (module.pending == null) {
            module.pending = new Module.Pending[module.spec().synced().length];
        }
        if (module.pending[index] == null) {
            module.pending[index] = new Module.Pending();
        }
        return module.pending[index];
    }

    private static void clearPending(Module<?> module, BitSet fields) {
        if (module.pending == null) {
            return;
        }
        for (int i = fields.nextSetBit(0); i >= 0; i = fields.nextSetBit(i + 1)) {
            module.pending[i] = null;
        }
    }

    /**
     * The fields a side checks for changes, or null for all of them. A client only sends back client mutable fields.
     */
    static BitSet watchedOn(Side side, Module<?> module) {
        return side == Side.CLIENT ? module.spec().clientMutable() : null;
    }

    private void queue(ModuleSystem.SideState state, Module<?> module) {
        if (!module.queued) {
            module.queued = true;
            state.dirty.add(module);
        }
    }

    void tick(Side side) {
        ModuleSystem.SideState state = system.state(side);
        if (state == null) {
            return;
        }
        state.ticked = true;
        state.tick++;
    }

    void flushDirty(Side side, DirtyConsumer consumer) {
        flushDirty(side, module -> true, consumer);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    void flushDirty(Side side, Predicate<Module<?>> only, DirtyConsumer consumer) {
        ModuleSystem.SideState state = system.state(side);
        if (state == null) {
            return;
        }
        long now = state.ticked ? state.tick : ++state.tick;
        state.watchers.forEach((Module module) -> {
            if (!only.test(module)) {
                return;
            }
            ModuleType<?, ?> type = module.type;
            if (type.diffEvery > 1 && Math.floorMod(now + System.identityHashCode(module), type.diffEvery) != 0) {
                return;
            }
            if (module.dirty == null) {
                module.dirty = new BitSet();
            }
            long start = System.nanoTime();
            if (module.snapshot != null && module.spec().detectChanges(module.data(), module.snapshot, module.dirty, watchedOn(side, module))) {
                queue(state, module);
            }
            if (module.entries != null) {
                EntryWatch.detect(system, module);
            }
            type.diffNanos += System.nanoTime() - start;
            type.diffs++;
        });
        if (state.dirty.isEmpty()) {
            return;
        }
        List<Module<?>> pending = new ArrayList<>(state.dirty);
        state.dirty.clear();
        for (Module<?> module : pending) {
            module.queued = false;
            if (!module.attached) {
                module.dirty.clear();
                module.pending = null;
                continue;
            }
            if (!only.test(module)) {
                queue(state, module);
                continue;
            }
            if (side == Side.CLIENT) {
                module.dirty.and(module.spec().clientMutable());
            }
            BitSet due = due(module, now);
            if (!due.isEmpty()) {
                system.fire(module, ModuleEvents.CHANGED, new SyncedFields(module.spec(), (BitSet) due.clone()));
                consumer.accept(module, due);
                EntryWatch.sent(module, due);
                clearPending(module, due);
                if (module.snapshot != null) {
                    module.spec().refreshSnapshot(module.data(), module.snapshot, due);
                }
            }
            module.dirty.andNot(due);
            if (!module.dirty.isEmpty()) {
                queue(state, module);
            }
        }
    }

    /**
     * The dirty fields of the module that are past their send interval, which are marked as sent now. Fields that aren't
     * stay dirty for a later flush.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static BitSet due(Module<?> module, long now) {
        ObjectSpec spec = module.spec();
        if (!spec.throttles()) {
            return module.dirty;
        }
        if (module.sentAt == null) {
            module.sentAt = new long[spec.synced().length];
            Arrays.fill(module.sentAt, Long.MIN_VALUE / 2);
        }
        BitSet due = (BitSet) module.dirty.clone();
        for (int i = due.nextSetBit(0); i >= 0; i = due.nextSetBit(i + 1)) {
            int interval = spec.interval(i);
            if (interval > 0 && now - module.sentAt[i] < interval) {
                due.clear(i);
            } else {
                module.sentAt[i] = now;
            }
        }
        return due;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    void acceptRemote(Module<?> module, BitSet fields) {
        if (module.snapshot != null) {
            module.spec().refreshSnapshot(module.data(), module.snapshot, fields);
        }
        if (module.dirty != null) {
            module.dirty.andNot(fields);
        }
        clearPending(module, fields);
        EntryWatch.received(module, fields);
        system.fire(module, ModuleEvents.SYNCED, new SyncedFields(module.spec(), fields));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    void resetFields(Module<?> module, BitSet fields) {
        Module fresh = module.type.create();
        fresh.init(module.attachment, module.type, behaviors.size());
        ObjectSpec spec = module.spec();
        for (int i = fields.nextSetBit(0); i >= 0; i = fields.nextSetBit(i + 1)) {
            spec.synced()[i].copy(fresh.data(), module.data());
        }
        acceptRemote(module, fields);
    }

    void writeLocator(DataBuffer buffer, Module<?> module, DataContext context) {
        writeTarget(buffer, module.attachment, module.type, context);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    void writeTarget(DataBuffer buffer, Attachment attachment, ModuleType<?, ?> type, DataContext context) {
        AttachmentType attachmentType = attachment.attachmentType();
        buffer.putVarInt(attachmentType.index());
        attachmentType.writeKey(buffer, attachment, context);
        buffer.putVarInt(type.index);
    }

    ModuleSystem.Target readTarget(DataBuffer buffer, Side side, DataContext context) {
        int attachmentIndex = buffer.takeVarInt();
        if (attachmentIndex < 0 || attachmentIndex >= attachmentTypes.size()) {
            throw new DataException("Unknown attachment type " + attachmentIndex);
        }
        Attachment attachment = attachmentTypes.get(attachmentIndex).readKey(buffer, side, context);
        int typeIndex = buffer.takeVarInt();
        if (typeIndex < 0 || typeIndex >= types.size()) {
            throw new DataException("Unknown module type " + typeIndex);
        }
        return new ModuleSystem.Target(attachment, types.get(typeIndex));
    }

    Module<?> readLocator(DataBuffer buffer, Side side, DataContext context) {
        ModuleSystem.Target target = readTarget(buffer, side, context);
        return target.attachment() == null ? null : target.attachment().modules().get(target.type());
    }
}
