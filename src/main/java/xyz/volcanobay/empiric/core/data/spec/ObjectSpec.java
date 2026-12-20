package xyz.volcanobay.empiric.core.data.spec;

import xyz.volcanobay.empiric.core.data.*;
import xyz.volcanobay.empiric.core.data.layout.ClassLayout;
import xyz.volcanobay.empiric.core.data.layout.FieldIO;
import xyz.volcanobay.empiric.core.data.layout.FieldLayout;
import xyz.volcanobay.empiric.core.data.layout.KeyedFormat;
import xyz.volcanobay.empiric.core.data.schema.Schema;
import xyz.volcanobay.empiric.core.data.schema.SchemaContext;
import xyz.volcanobay.empiric.core.data.schema.Schemas;
import xyz.volcanobay.empiric.core.data.tree.DataNode;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Map;
import java.util.function.IntFunction;
import java.util.function.IntPredicate;

public final class ObjectSpec<T> implements Spec<T> {

    private final ClassLayout layout;
    private final FieldIO[] fields;
    private final FieldIO[] saved;
    private final FieldIO[] synced;
    private final int[] watched;
    private final BitSet clientMutable = new BitSet();
    private final Map<String, FieldIO> byId;
    private final int[] intervals;
    private final boolean throttled;
    private final DeltaSpec<Object>[] deltas;
    private final int[] trackedDeltas;

    public ObjectSpec(ClassLayout layout, Resolution resolution, SpecRegistry registry) {
        this.layout = layout;
        Mode own = registry.mode(layout.type(), resolution, true, layout.mode());
        Resolution inherited = resolution.child(own);
        List<FieldLayout> layouts = layout.fields();
        this.fields = new FieldIO[layouts.size()];
        List<FieldIO> saved = new ArrayList<>();
        List<FieldIO> synced = new ArrayList<>();
        List<Integer> watched = new ArrayList<>();
        for (int i = 0; i < fields.length; i++) {
            FieldLayout field = layouts.get(i);
            FieldIO io = FieldIO.bind(field, inherited, registry);
            fields[i] = io;
            if (field.save()) {
                saved.add(io);
            }
            if (field.sync()) {
                if (field.watch()) {
                    watched.add(synced.size());
                }
                if (field.clientMutable()) {
                    clientMutable.set(synced.size());
                }
                synced.add(io);
            }
        }
        this.saved = saved.toArray(FieldIO[]::new);
        this.synced = synced.toArray(FieldIO[]::new);
        this.watched = watched.stream().mapToInt(Integer::intValue).toArray();
        this.byId = KeyedFormat.index(this.saved);
        this.intervals = new int[this.synced.length];
        boolean throttled = false;
        for (int i = 0; i < intervals.length; i++) {
            intervals[i] = this.synced[i].layout().interval();
            throttled |= intervals[i] > 0;
        }
        this.throttled = throttled;
        this.deltas = deltas(this.synced);
        List<Integer> trackedDeltas = new ArrayList<>();
        for (int i = 0; i < deltas.length; i++) {
            if (deltas[i] != null && this.synced[i].layout().data().track()) {
                trackedDeltas.add(i);
            }
        }
        this.trackedDeltas = trackedDeltas.stream().mapToInt(Integer::intValue).toArray();
    }

    /**
     * The synced delta fields whose entries are compared one by one at each flush.
     */
    public int[] trackedDeltas() {
        return trackedDeltas;
    }

    @SuppressWarnings("unchecked")
    private static DeltaSpec<Object>[] deltas(FieldIO[] synced) {
        DeltaSpec<Object>[] deltas = new DeltaSpec[synced.length];
        for (int i = 0; i < synced.length; i++) {
            if (!synced[i].layout().delta()) {
                continue;
            }
            if (!(synced[i].spec() instanceof DeltaSpec<?> spec) || !spec.supportsDelta()) {
                throw new DataException(synced[i].layout().describe() + " is a delta field but isn't a map or set");
            }
            deltas[i] = (DeltaSpec<Object>) spec;
        }
        return deltas;
    }

    /**
     * Whether the synced field at {@code index} is a {@code @Data(delta = true)} map or set.
     */
    public boolean isDelta(int index) {
        return deltas[index] != null;
    }

    public DeltaSpec<Object> delta(int index) {
        return deltas[index];
    }

    public ClassLayout layout() {
        return layout;
    }

    @Override
    public Schema describe(SchemaContext context) {
        List<Schema.Field> described = new ArrayList<>();
        for (FieldIO field : saved) {
            FieldLayout fieldLayout = field.layout();
            Schema schema = field.spec() == null ? Schemas.primitive(fieldLayout.type()) : context.describe(field.spec());
            described.add(new Schema.Field(fieldLayout.id(), List.of(fieldLayout.aliases()), Schemas.ranged(schema, fieldLayout.range()), fieldLayout.doc()));
        }
        Doc doc = layout.type().getAnnotation(Doc.class);
        return new Schema.Obj(layout.type().getSimpleName(), doc == null ? "" : doc.value(), described, null, defaults(context));
    }

    @SuppressWarnings("unchecked")
    private DataNode defaults(SchemaContext context) {
        T instance;
        try {
            instance = (T) layout.newInstance();
        } catch (RuntimeException e) {
            return null;
        }
        return context.write(this, instance);
    }

    public FieldIO[] synced() {
        return synced;
    }

    public int syncIndex(String id) {
        for (int i = 0; i < synced.length; i++) {
            if (synced[i].id().equals(id)) {
                return i;
            }
        }
        throw new DataException(layout.type().getName() + " has no synced field \"" + id + "\"");
    }

    /**
     * Whether any synced field has a {@link xyz.volcanobay.empiric.core.data.Data#interval()}.
     */
    public boolean throttles() {
        return throttled;
    }

    /**
     * The fewest ticks between sends of the synced field at {@code index}.
     */
    public int interval(int index) {
        return intervals[index];
    }

    public BitSet clientMutable() {
        return (BitSet) clientMutable.clone();
    }

    public boolean isClientMutable(int index) {
        return clientMutable.get(index);
    }

    public boolean hasClientMutable() {
        return !clientMutable.isEmpty();
    }

    public void writeFramed(DataBuffer buffer, T value, BitSet dirty, DataContext context) {
        buffer.putVarInt(dirty.cardinality());
        for (int i = dirty.nextSetBit(0); i >= 0; i = dirty.nextSetBit(i + 1)) {
            buffer.putVarInt(i);
            int position = buffer.writePosition();
            buffer.putInt(0);
            synced[i].write(buffer, value, context);
            buffer.patchInt(position, buffer.writePosition() - position - 4);
        }
    }

    public BitSet readFramed(DataBuffer buffer, T value, DataContext context, IntPredicate allow) {
        BitSet applied = new BitSet();
        int count = buffer.takeVarInt();
        for (int i = 0; i < count; i++) {
            int index = buffer.takeVarInt();
            int length = buffer.takeInt();
            if (length < 0 || length > buffer.readable()) {
                throw new DataException(layout.type().getName() + " sent a field of " + length + " bytes with only " + buffer.readable() + " left");
            }
            if (index < 0 || index >= synced.length || !allow.test(index)) {
                buffer.skip(length);
                continue;
            }
            synced[index].read(buffer.wrap(buffer.takeBytes(length)), value, context);
            applied.set(index);
        }
        return applied;
    }

    public boolean watches() {
        return watched.length > 0;
    }

    public Object[] snapshot(T value) {
        Object[] snapshot = new Object[watched.length];
        for (int i = 0; i < watched.length; i++) {
            snapshot[i] = synced[watched[i]].snapshot(value);
        }
        return snapshot;
    }

    /**
     * Re-snapshots the watched fields among {@code fields}, leaving the others to keep detecting local changes.
     */
    public void refreshSnapshot(T value, Object[] snapshot, BitSet fields) {
        for (int i = 0; i < watched.length; i++) {
            if (fields.get(watched[i])) {
                snapshot[i] = synced[watched[i]].snapshot(value);
            }
        }
    }

    public boolean detectChanges(T value, Object[] snapshot, BitSet dirty) {
        return detectChanges(value, snapshot, dirty, null);
    }

    /**
     * Whether any watched field among {@code only} is watched, or any at all if it's null.
     */
    public boolean watches(BitSet only) {
        if (only == null) {
            return watches();
        }
        for (int index : watched) {
            if (only.get(index)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Compares the watched fields with the snapshot and marks the changed ones in {@code dirty}. Fields that are already
     * dirty are skipped, their snapshot is refreshed when they're sent, and so are fields outside {@code only} unless it
     * is null.
     */
    public boolean detectChanges(T value, Object[] snapshot, BitSet dirty, BitSet only) {
        boolean changed = false;
        for (int i = 0; i < watched.length; i++) {
            if (dirty.get(watched[i]) || only != null && !only.get(watched[i])) {
                continue;
            }
            FieldIO field = synced[watched[i]];
            if (!field.matches(value, snapshot[i])) {
                snapshot[i] = field.snapshot(value);
                dirty.set(watched[i]);
                changed = true;
            }
        }
        return changed;
    }

    @Override
    public void write(DataBuffer buffer, T value, DataContext context) {
        if (context.keyed()) {
            KeyedFormat.write(buffer, value, saved, layout.version(), context);
            return;
        }
        for (FieldIO field : synced) {
            field.write(buffer, value, context);
        }
    }

    public void writeDirty(DataBuffer buffer, T value, BitSet dirty, DataContext context) {
        writeDirty(buffer, value, dirty, index -> null, context);
    }

    /**
     * Writes the fields in {@code dirty}. A delta field is written as the entries {@code deltas} gives for it, or whole
     * if that returns null.
     */
    public void writeDirty(DataBuffer buffer, T value, BitSet dirty, IntFunction<FieldDelta> deltas, DataContext context) {
        buffer.putVarInt(dirty.cardinality());
        for (int i = dirty.nextSetBit(0); i >= 0; i = dirty.nextSetBit(i + 1)) {
            buffer.putVarInt(i);
            if (this.deltas[i] == null) {
                synced[i].write(buffer, value, context);
                continue;
            }
            FieldDelta delta = deltas.apply(i);
            buffer.putBoolean(delta != null);
            if (delta == null) {
                synced[i].write(buffer, value, context);
            } else {
                this.deltas[i].writeDelta(buffer, synced[i].get(value), delta, context);
            }
        }
    }

    public BitSet readDirty(DataBuffer buffer, T value, DataContext context) {
        BitSet read = new BitSet();
        int count = buffer.takeVarInt();
        for (int i = 0; i < count; i++) {
            int index = buffer.takeVarInt();
            if (index < 0 || index >= synced.length) {
                throw new DataException(layout.type().getName() + " has no synced field at " + index);
            }
            if (deltas[index] != null && buffer.takeBoolean()) {
                Object existing = synced[index].get(value);
                if (existing == null) {
                    throw new DataException(synced[index].layout().describe() + " got a delta but is null");
                }
                deltas[index].readDelta(buffer, existing, context);
            } else {
                synced[index].read(buffer, value, context);
            }
            read.set(index);
        }
        return read;
    }

    @Override
    @SuppressWarnings("unchecked")
    public T read(DataBuffer buffer, DataContext context) {
        return update(buffer, (T) layout.newInstance(), context);
    }

    @Override
    public T update(DataBuffer buffer, T existing, DataContext context) {
        if (context.keyed()) {
            KeyedFormat.read(buffer, existing, byId, layout.type(), layout.version(), context);
            return existing;
        }
        for (FieldIO field : synced) {
            field.read(buffer, existing, context);
        }
        return existing;
    }

    @Override
    public boolean supportsUpdate() {
        return true;
    }

    @Override
    public Mode defaultMode() {
        return layout.mode();
    }

    @Override
    @SuppressWarnings("unchecked")
    public T copy(T value) {
        if (!layout.constructible()) {
            return value;
        }
        return copyInto(value, (T) layout.newInstance());
    }

    @Override
    public T copyInto(T source, T target) {
        for (FieldIO field : fields) {
            field.copy(source, target);
        }
        return target;
    }

    @Override
    public Object capture(T value) {
        Object[] image = new Object[fields.length];
        for (int i = 0; i < fields.length; i++) {
            image[i] = fields[i].snapshot(value);
        }
        return image;
    }

    @Override
    public boolean matches(T value, Object captured) {
        Object[] image = (Object[]) captured;
        for (int i = 0; i < fields.length; i++) {
            if (!fields[i].matches(value, image[i])) {
                return false;
            }
        }
        return true;
    }

    @Override
    public boolean same(T first, T second) {
        if (first == second) {
            return true;
        }
        for (FieldIO field : fields) {
            if (!field.same(first, second)) {
                return false;
            }
        }
        return true;
    }

    @Override
    public void print(T value, DataPrinter printer) {
        printer.open(layout.type().getSimpleName() + " {");
        for (FieldIO field : fields) {
            field.print(value, printer);
        }
        printer.close("}");
    }
}
