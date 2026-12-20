package xyz.volcanobay.empiric.core.module;

import xyz.volcanobay.empiric.core.attachment.Attachment;
import xyz.volcanobay.empiric.core.attachment.AttachmentType;
import xyz.volcanobay.empiric.core.data.DataContext;
import xyz.volcanobay.empiric.core.data.DataException;
import xyz.volcanobay.empiric.core.data.Track;
import xyz.volcanobay.empiric.core.data.spec.ObjectSpec;
import xyz.volcanobay.empiric.core.data.spec.StaticSpec;
import xyz.volcanobay.empiric.core.data.tree.DataNode;
import xyz.volcanobay.empiric.core.data.tree.TreeDataBuffer;

import java.util.*;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

public class ModuleType<M extends Module<A>, A extends Attachment> {

    private String id;
    private final Class<M> moduleClass;
    private final AttachmentType<A, ?> attachmentType;
    private final Supplier<M> factory;
    private final Predicate<A> rule;
    private final Runnable onEnable;
    private final Runnable onDisable;
    private final Set<DropPolicy> drops;
    private final List<ModuleType<?, ?>> requires;
    private final List<ModuleType<?, ?>> uses;
    private final Tracking moduleTracking;
    private final Map<String, Tracking> fieldTracking;
    private Tracking[] fieldTrackers = new Tracking[0];
    private final Map<String, EntryTracking> entryTracking;
    private EntryTracking[] entryTrackers = new EntryTracking[0];
    final int diffEvery;
    long diffNanos;
    long diffs;
    final ModuleEventBus events = new ModuleEventBus();
    ModuleSystem system;
    int index = -1;
    List<BehaviorKey<?>> behaviors = List.of();
    ObjectSpec<M> spec;
    StaticSpec statics;
    boolean synced;
    volatile boolean enabled;
    volatile boolean inUse;
    ModuleDependency[] requireFields = new ModuleDependency[0];
    ModuleDependency[] parentFields = new ModuleDependency[0];
    volatile ModuleType<?, ?>[] fieldTypes;
    volatile List<ModuleType<?, ?>> requiredTypes;

    protected ModuleType(Builder<M, A, ?> builder) {
        this.id = builder.id == null ? null : builder.id.empiriccore$id();
        this.moduleClass = builder.moduleClass;
        this.attachmentType = builder.attachmentType;
        this.factory = builder.factory;
        this.rule = builder.rule;
        this.onEnable = builder.onEnable;
        this.onDisable = builder.onDisable;
        this.drops = Set.copyOf(builder.drops);
        this.requires = List.copyOf(builder.requires);
        this.uses = List.copyOf(builder.uses);
        this.moduleTracking = builder.moduleTracking;
        this.fieldTracking = Map.copyOf(builder.fieldTracking);
        this.entryTracking = Map.copyOf(builder.entryTracking);
        this.diffEvery = builder.diffEvery;
    }

    /**
     * How many flushes pass between change checks of each module of this type. 1 checks every flush.
     */
    public int diffEvery() {
        return diffEvery;
    }

    /**
     * The total time spent checking modules of this type for changes, in nanoseconds.
     */
    public long diffNanos() {
        return diffNanos;
    }

    /**
     * How many change checks of modules of this type have run.
     */
    public long diffs() {
        return diffs;
    }

    /**
     * Whether the module or any of its fields decides per viewer what it gets.
     */
    public boolean tracks() {
        return moduleTracking != null || fieldTrackers.length > 0 || entryTrackers.length > 0;
    }

    /**
     * What the viewer gets of the module as a whole. Anything but {@link Track#SYNC} means none of its fields.
     */
    public Track track(M module, Object viewer) {
        return moduleTracking == null ? Track.SYNC : moduleTracking.track(module, viewer);
    }

    /**
     * What the viewer gets of the synced field at {@code index} in {@link ObjectSpec#synced()}.
     */
    public Track track(M module, int index, Object viewer) {
        Tracking tracking = index < fieldTrackers.length ? fieldTrackers[index] : null;
        return tracking == null ? Track.SYNC : tracking.track(module, viewer);
    }

    /**
     * Whether the synced field at {@code index} has a tracker for its entries.
     */
    public boolean tracksEntries(int index) {
        return index < entryTrackers.length && entryTrackers[index] != null;
    }

    /**
     * What the viewer gets of one entry of a delta field, once the field itself is {@link Track#SYNC}.
     */
    public Track track(M module, int index, Object key, Object entry, Object viewer) {
        return entryTrackers[index].track(module, key, entry, viewer);
    }

    void resolveTracking() {
        if (!fieldTracking.isEmpty()) {
            fieldTrackers = new Tracking[spec.synced().length];
            fieldTracking.forEach((field, tracking) -> fieldTrackers[spec.syncIndex(field)] = tracking);
        }
        if (!entryTracking.isEmpty()) {
            entryTrackers = new EntryTracking[spec.synced().length];
            entryTracking.forEach((path, tracking) -> {
                String[] parts = path.split("\\.", -1);
                if (parts.length != 2 || !parts[1].equals("*")) {
                    throw new DataException(id + " tracks entries at \"" + path + "\", which has to be a delta field and \".*\", such as \"signals.*\"");
                }
                int index = spec.syncIndex(parts[0]);
                if (!spec.isDelta(index)) {
                    throw new DataException(id + " tracks the entries of " + parts[0] + ", which isn't a @Data(delta = true) map or set");
                }
                entryTrackers[index] = tracking;
            });
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private record EntryTracking(Class<?> viewer, EntryTracker tracker) {

        Track track(Object module, Object key, Object entry, Object viewer) {
            if (!this.viewer.isInstance(viewer)) {
                throw new IllegalArgumentException("Expected a " + this.viewer.getName() + " viewer, got " + viewer);
            }
            return tracker.track(module, key, entry, viewer);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private record Tracking(Class<?> viewer, Tracker tracker) {

        Track track(Object module, Object viewer) {
            if (!this.viewer.isInstance(viewer)) {
                throw new IllegalArgumentException("Expected a " + this.viewer.getName() + " viewer, got " + viewer);
            }
            return tracker.track(module, viewer);
        }
    }

    /**
     * The types this one needs enabled, which are the ones from the builder and the ones named by {@link Requires} fields.
     *
     * @throws IllegalStateException if a {@link Requires} field names a type that isn't registered or has no usable type,
     *                               or the requirements form a cycle
     */
    public List<ModuleType<?, ?>> requires() {
        List<ModuleType<?, ?>> resolved = requiredTypes;
        if (resolved != null) {
            return resolved;
        }
        return system == null ? requires : system.resolveRequires(this);
    }

    List<ModuleType<?, ?>> declaredRequires() {
        return requires;
    }

    /**
     * The types this one needs once a module of it is in use, subscribed the first time one attaches or loads on the
     * server. See {@link Builder#uses}.
     */
    public List<ModuleType<?, ?>> uses() {
        return uses;
    }

    /**
     * Whether a module of this type has attached or loaded on the server since its {@link #uses} were last released.
     */
    public boolean isInUse() {
        return inUse;
    }

    public Set<DropPolicy> drops() {
        return drops;
    }

    public boolean dropsOn(DropPolicy policy) {
        return drops.contains(policy);
    }

    public boolean persists() {
        return !drops.contains(DropPolicy.UNLOAD);
    }

    public static <M extends Module<A>, A extends Attachment> Builder<M, A, ModuleType<M, A>> builder(ModuleId id, Class<M> moduleClass, AttachmentType<A, ?> attachmentType, Supplier<M> factory) {
        return new Builder<>(id, moduleClass, attachmentType, factory, ModuleType::new);
    }

    public static <M extends Module<A>, A extends Attachment, T extends ModuleType<M, A>> Builder<M, A, T> builder(ModuleId id, Class<M> moduleClass, AttachmentType<A, ?> attachmentType, Supplier<M> factory, Function<Builder<M, A, T>, T> constructor) {
        return new Builder<>(id, moduleClass, attachmentType, factory, constructor);
    }

    /**
     * A builder for a type whose id is given later, with {@link #assignId(String)} or by {@code @Register}.
     */
    public static <M extends Module<A>, A extends Attachment> Builder<M, A, ModuleType<M, A>> builder(Class<M> moduleClass, AttachmentType<A, ?> attachmentType, Supplier<M> factory) {
        return new Builder<>(null, moduleClass, attachmentType, factory, ModuleType::new);
    }

    public static <M extends Module<A>, A extends Attachment, T extends ModuleType<M, A>> Builder<M, A, T> builder(Class<M> moduleClass, AttachmentType<A, ?> attachmentType, Supplier<M> factory, Function<Builder<M, A, T>, T> constructor) {
        return new Builder<>(null, moduleClass, attachmentType, factory, constructor);
    }

    /**
     * Sets the id of a type built without one. Assigning the id it already has does nothing.
     *
     * @throws IllegalStateException if the type has a different id or is already registered
     */
    public final void assignId(String id) {
        if (id.equals(this.id)) {
            return;
        }
        if (this.id != null || index >= 0) {
            throw new IllegalStateException("Module type " + (this.id == null ? moduleClass.getName() : this.id) + " can't be given the id " + id);
        }
        this.id = id;
    }

    public M get(A attachment) {
        return attachment == null ? null : attachment.modules().get(this);
    }

    public final ModuleSystem system() {
        if (system == null) {
            throw new IllegalStateException("Module type " + (id == null ? moduleClass.getName() : id) + " isn't registered");
        }
        return system;
    }

    public M attach(A attachment) {
        return system().attach(attachment, this);
    }

    public boolean detach(A attachment) {
        return attachment != null && system().detach(attachment, this);
    }

    /**
     * Listens to an event on every module of this type, and subscribes {@code modId} to the type.
     */
    public <E> void listen(String modId, ModuleEvent<E> event, ModuleEventListener<? super M, ? super E> listener) {
        listen(modId, event, listener, EventOrder.NONE);
    }

    /**
     * Listens like {@link #listen(String, ModuleEvent, ModuleEventListener)}, and places the listener among the other
     * types' listeners when the event is raised on an attachment.
     */
    public <E> void listen(String modId, ModuleEvent<E> event, ModuleEventListener<? super M, ? super E> listener, EventOrder order) {
        String owner = ModuleSystem.listenerId(modId);
        events.add(owner, event, listener, order);
        system().subscribe(owner, this);
    }

    public boolean unlisten(String modId) {
        String owner = ModuleSystem.listenerId(modId);
        if (!events.remove(owner)) {
            return false;
        }
        system().unsubscribe(owner, this);
        return true;
    }

    public <E> void fire(M module, ModuleEvent<E> event, E payload) {
        system().fire(module, event, payload);
    }

    public ModuleEventBus events() {
        return events;
    }

    public String id() {
        return id;
    }

    public Class<M> moduleClass() {
        return moduleClass;
    }

    public AttachmentType<A, ?> attachmentType() {
        return attachmentType;
    }

    public int index() {
        return index;
    }

    public List<BehaviorKey<?>> behaviors() {
        return behaviors;
    }

    public boolean has(BehaviorKey<?> behavior) {
        return behaviors.contains(behavior);
    }

    public ObjectSpec<M> spec() {
        return spec;
    }

    /**
     * The object whose {@code @Data} fields hold this module's data. Defaults to the module itself.
     */
    public Object data(M module) {
        return module;
    }

    /**
     * The spec that reads and writes {@link #data(Module)} of this module.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public ObjectSpec<Object> spec(M module) {
        return (ObjectSpec) spec;
    }

    /**
     * Writes the module's data as a tree, the way {@link #spec(Module)} writes it with {@code context}.
     */
    public DataNode toNode(M module, DataContext context) {
        TreeDataBuffer buffer = TreeDataBuffer.writer();
        spec(module).write(buffer, data(module), context);
        return buffer.result();
    }

    public StaticSpec statics() {
        return statics;
    }

    public boolean synced() {
        return synced;
    }

    public boolean watches() {
        return synced && spec.watches();
    }

    public boolean isEnabled() {
        return enabled;
    }

    public boolean autoAttaches() {
        return rule != null;
    }

    boolean accepts(A attachment) {
        return rule != null && rule.test(attachment);
    }

    M create() {
        return factory.get();
    }

    /**
     * A new module from the type's factory that isn't attached anywhere, for reading data into to check it. It can't be
     * attached later.
     */
    public M newDetached() {
        return factory.get();
    }

    void enabled() {
        if (onEnable != null) {
            onEnable.run();
        }
    }

    void disabled() {
        if (onDisable != null) {
            onDisable.run();
        }
    }

    @Override
    public String toString() {
        return id == null ? moduleClass.getName() : id;
    }

    public static class Builder<M extends Module<A>, A extends Attachment, T extends ModuleType<M, A>> {

        private final ModuleId id;
        private final Class<M> moduleClass;
        private final AttachmentType<A, ?> attachmentType;
        private final Supplier<M> factory;
        private Predicate<A> rule;
        private Runnable onEnable;
        private Runnable onDisable;
        private final Set<DropPolicy> drops = new HashSet<>();
        private final List<ModuleType<?, ?>> requires = new ArrayList<>();
        private final List<ModuleType<?, ?>> uses = new ArrayList<>();
        private Tracking moduleTracking;
        private final Map<String, Tracking> fieldTracking = new LinkedHashMap<>();
        private final Map<String, EntryTracking> entryTracking = new LinkedHashMap<>();
        private int diffEvery = 1;
        private final Function<Builder<M, A, T>, T> constructor;

        protected Builder(ModuleId id, Class<M> moduleClass, AttachmentType<A, ?> attachmentType, Supplier<M> factory, Function<Builder<M, A, T>, T> constructor) {
            this.id = id;
            this.moduleClass = moduleClass;
            this.attachmentType = attachmentType;
            this.factory = factory;
            this.constructor = constructor;
        }

        private String name() {
            return id == null ? moduleClass.getName() : id.empiriccore$id();
        }

        public Builder<M, A, T> autoAttach(Predicate<A> rule) {
            this.rule = rule;
            return this;
        }

        public Builder<M, A, T> autoAttach() {
            return autoAttach(attachment -> true);
        }

        public Builder<M, A, T> onEnable(Runnable onEnable) {
            this.onEnable = onEnable;
            return this;
        }

        public Builder<M, A, T> onDisable(Runnable onDisable) {
            this.onDisable = onDisable;
            return this;
        }

        public Builder<M, A, T> drop(DropPolicy... policies) {
            this.drops.addAll(Arrays.asList(policies));
            return this;
        }

        /**
         * Types that are subscribed whenever this one is, so one feature turns on the features it builds on. Nothing is
         * attached. For a sibling module on the same holder that this module reads, use a {@link Requires} field, which
         * also attaches it and sets the field.
         */
        public Builder<M, A, T> requires(ModuleType<?, ?>... types) {
            this.requires.addAll(Arrays.asList(types));
            return this;
        }

        /**
         * Types this one needs while its modules are in a world. Unlike {@link #requires}, which subscribes them as soon
         * as this type is subscribed, they're subscribed the first time a module of this type attaches or loads on the
         * server, and stay until {@link ModuleSystem#releaseUses} (the server stopping).
         */
        public Builder<M, A, T> uses(ModuleType<?, ?>... types) {
            this.uses.addAll(Arrays.asList(types));
            return this;
        }

        /**
         * Decides which viewers get this module at all, for example {@code track(ServerPlayer.class, MyModule::inRange)}.
         * A viewer that isn't {@link Track#SYNC} gets none of its fields.
         */
        public <V> Builder<M, A, T> track(Class<V> viewer, Tracker<? super M, ? super V> tracker) {
            this.moduleTracking = new Tracking(viewer, tracker);
            return this;
        }

        /**
         * Decides which viewers get the synced field with this id, for example
         * {@code track("signals", ServerPlayer.class, MyModule::nearby)}. Only checked for viewers the module-level
         * tracker lets through.
         */
        public <V> Builder<M, A, T> track(String field, Class<V> viewer, Tracker<? super M, ? super V> tracker) {
            if (fieldTracking.putIfAbsent(field, new Tracking(viewer, tracker)) != null) {
                throw new IllegalStateException(name() + " already tracks " + field);
            }
            return this;
        }

        /**
         * Decides which viewers get each entry of a {@code @Data(delta = true)} map or set field, for example
         * {@code trackEntries("signals.*", ServerPlayer.class, MyModule::inRange)}. The path is the field's id and
         * {@code .*}. Paths into the entries themselves aren't supported.
         */
        public <K, E, V> Builder<M, A, T> trackEntries(String path, Class<V> viewer, EntryTracker<? super M, K, E, ? super V> tracker) {
            if (entryTracking.putIfAbsent(path, new EntryTracking(viewer, tracker)) != null) {
                throw new IllegalStateException(name() + " already tracks " + path);
            }
            return this;
        }

        /**
         * Checks each module for changed fields only every {@code flushes} flushes instead of every one, for large
         * modules whose changes may arrive a little late. Modules are spread across the flushes.
         */
        public Builder<M, A, T> diffEvery(int flushes) {
            if (flushes < 1) {
                throw new IllegalArgumentException("diffEvery has to be at least 1, got " + flushes);
            }
            this.diffEvery = flushes;
            return this;
        }

        public T build() {
            return constructor.apply(this);
        }
    }
}
