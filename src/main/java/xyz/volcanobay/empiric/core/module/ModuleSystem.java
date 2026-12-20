package xyz.volcanobay.empiric.core.module;

import xyz.volcanobay.empiric.core.attachment.Attachment;
import xyz.volcanobay.empiric.core.attachment.AttachmentType;
import xyz.volcanobay.empiric.core.attachment.ModuleAttachment;
import xyz.volcanobay.empiric.core.attachment.ModuleAttachmentType;
import xyz.volcanobay.empiric.core.data.*;
import xyz.volcanobay.empiric.core.data.tree.DataNode;
import xyz.volcanobay.empiric.core.data.tree.TreeDataBuffer;
import xyz.volcanobay.empiric.core.system.SystemScheduler;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;


public final class ModuleSystem {

    private final SpecRegistry specs;
    private final List<AttachmentType<?, ?>> attachmentTypes = new ArrayList<>();
    private final Map<String, AttachmentType<?, ?>> attachmentsById = new HashMap<>();
    private final List<BehaviorKey<?>> behaviors = new ArrayList<>();
    private final List<ModuleType<?, ?>> types = new ArrayList<>();
    private final Map<String, ModuleType<?, ?>> typesById = new HashMap<>();
    private final Map<ModuleType<?, ?>, Set<String>> subscribers = new HashMap<>();
    private final SideState[] sides = {new SideState(), new SideState()};
    private final ModuleAttachmentType moduleAttachments;
    private final ModuleEventBus listeners = new ModuleEventBus();
    private final Map<Class<?>, List<ModuleType<?, ?>>> typesByClass = new HashMap<>();
    private final QueryTracker queries = new QueryTracker();
    private Function<byte[], DataBuffer> buffers = ByteArrayDataBuffer::new;
    private BiConsumer<String, Throwable> errors = (message, error) -> {
        System.err.println(message);
        error.printStackTrace();
    };
    private final ModuleDependencies dependencies = new ModuleDependencies(this, typesByClass);
    private final ModulePersistence persistence = new ModulePersistence(this, dependencies, typesById, types, behaviors);
    private final ModuleSync sync = new ModuleSync(this, attachmentTypes, types, behaviors);
    private boolean frozen;
    private volatile boolean followUses = true;
    private final Map<ModuleEvent<?>, CachedRoute> routes = new ConcurrentHashMap<>();
    private final List<AttachRule> rules = new CopyOnWriteArrayList<>();


    public ModuleSystem(SpecRegistry specs) {
        this.specs = specs;
        this.moduleAttachments = registerAttachment(new ModuleAttachmentType(this));
    }

    public SpecRegistry specs() {
        return specs;
    }

    public ModuleAttachmentType moduleAttachments() {
        return moduleAttachments;
    }

    public void bufferFactory(Function<byte[], DataBuffer> buffers) {
        this.buffers = buffers;
    }

    /**
     * Listens to an event on modules of every type. Unlike {@link ModuleType#listen}, this subscribes nothing.
     *
     * @return a handle that removes the listener when run
     */
    public <E> Runnable listen(ModuleEvent<E> event, ModuleEventListener<Module<?>, ? super E> listener) {
        listeners.add("global", event, listener);
        return () -> listeners.remove(listener);
    }

    public <E> void fire(Module<?> module, ModuleEvent<E> event, E payload) {
        listeners.fire(module, event, payload, errors);
        module.type.events.fire(module, event, payload, errors);
    }

    /**
     * Raises the event on every module of the attachment that listens to it, through {@link Subscribe} methods or
     * {@link ModuleType#listen}. Listeners run in their {@link EventOrder}, otherwise in type registration order, on
     * the calling thread. A {@link CancellableEvent} stops at the first listener that cancels it. A listener that
     * throws goes to the error handler and the rest still run.
     *
     * @return the payload, for reading what the listeners wrote into it
     * @throws IllegalStateException if the listeners' orders form a cycle
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public <E> E raise(Attachment attachment, ModuleEvent<E> event, E payload) {
        ModuleSubscriptions.Route route = route(event);
        ModuleHolder holder = attachment.modules();
        for (int i = 0; i < route.types().length; i++) {
            Module<?> module = holder.get(route.types()[i]);
            if (module == null) {
                continue;
            }
            try {
                ((ModuleEventListener) route.listeners()[i]).on(module, payload);
            } catch (RuntimeException e) {
                errors.accept(route.owners()[i] + " failed handling " + event + " on " + module.type, e);
            }
            if (payload instanceof CancellableEvent cancellable && cancellable.isCancelled()) {
                break;
            }
        }
        return payload;
    }

    /**
     * Raises the event keyed by the payload's class ({@link ModuleEvent#of(Class)}). See
     * {@link #raise(Attachment, ModuleEvent, Object)}.
     */
    @SuppressWarnings("unchecked")
    public <E> E raise(Attachment attachment, E payload) {
        return raise(attachment, ModuleEvent.of((Class<E>) payload.getClass()), payload);
    }

    /**
     * The module types whose listeners {@link #raise} calls for the event, in order. Each type may appear more than once.
     */
    public List<ModuleType<?, ?>> listenerOrder(ModuleEvent<?> event) {
        return List.of(route(event).types());
    }

    private ModuleSubscriptions.Route route(ModuleEvent<?> event) {
        int version = ModuleEventBus.VERSION.get();
        int typeCount = types.size();
        CachedRoute cached = routes.get(event);
        if (cached != null && cached.version == version && cached.typeCount == typeCount) {
            return cached.route;
        }
        ModuleSubscriptions.Route route = ModuleSubscriptions.route(types, event);
        routes.put(event, new CachedRoute(version, typeCount, route));
        return route;
    }

    private record CachedRoute(int version, int typeCount, ModuleSubscriptions.Route route) {
    }

    public void errorHandler(BiConsumer<String, Throwable> errors) {
        this.errors = errors;
    }

    /**
     * Reports a problem to the error handler, for code that must not throw into its caller such as network receivers.
     */
    public void reportError(String message, Throwable error) {
        errors.accept(message, error);
    }

    public DataBuffer newBuffer() {
        return buffers.apply(new byte[0]);
    }

    private void checkOpen() {
        if (frozen) {
            throw new IllegalStateException("Modules can't be registered after the module system is frozen");
        }
    }

    public synchronized <T extends AttachmentType<?, ?>> T registerAttachment(T type) {
        checkOpen();
        if (attachmentsById.putIfAbsent(type.id(), type) != null) {
            throw new IllegalStateException("Attachment type " + type.id() + " is already registered");
        }
        type.assignIndex(attachmentTypes.size());
        attachmentTypes.add(type);
        return type;
    }

    public synchronized <B extends Behavior> BehaviorKey<B> registerBehavior(Class<B> type) {
        checkOpen();
        if (!types.isEmpty()) {
            throw new IllegalStateException("Behaviours must be registered before any module type, " + type.getName() + " was too late");
        }
        for (BehaviorKey<?> key : behaviors) {
            if (key.type() == type) {
                throw new IllegalStateException("Behaviour " + type.getName() + " is already registered");
            }
        }
        BehaviorKey<B> key = new BehaviorKey<>(type, behaviors.size());
        behaviors.add(key);
        for (SideState side : sides) {
            side.addBehavior(key);
        }
        return key;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public synchronized <T extends ModuleType<?, ?>> T register(T type) {
        registerType((ModuleType) type);
        return type;
    }

    private <M extends Module<A>, A extends Attachment> void registerType(ModuleType<M, A> type) {
        checkOpen();
        if (type.id() == null) {
            throw new IllegalStateException(type.moduleClass() + " has no id, give it one in its builder or register it with @Register");
        }
        if (type.system != null && type.system != this) {
            throw new IllegalStateException("Module type " + type.id() + " is already registered in another engine");
        }
        type.requireFields = ModuleDependency.scan(type.moduleClass(), Requires.class);
        type.parentFields = ModuleDependency.scan(type.moduleClass(), Parent.class);
        ModuleSubscriptions.register(type);
        if (typesById.putIfAbsent(type.id(), type) != null) {
            throw new IllegalStateException("Module type " + type.id() + " is already registered");
        }
        type.system = this;
        if (type.requireFields.length == 0) {
            type.requiredTypes = type.declaredRequires();
        }
        if (type.attachmentType().index() < 0) {
            throw new IllegalStateException(type.id() + " uses the unregistered attachment type " + type.attachmentType().id());
        }
        List<BehaviorKey<?>> owned = new ArrayList<>();
        for (BehaviorKey<?> behavior : behaviors) {
            if (behavior.type().isAssignableFrom(type.moduleClass())) {
                owned.add(behavior);
            }
        }
        type.index = types.size();
        type.behaviors = List.copyOf(owned);
        type.spec = specs.objectSpec(type.moduleClass());
        type.synced = type.spec.synced().length > 0 || SyncBehavior.class.isAssignableFrom(type.moduleClass());
        type.statics = specs.staticSpec(type.moduleClass());
        type.resolveTracking();
        types.add(type);
        typesByClass.computeIfAbsent(type.moduleClass(), key -> new ArrayList<>()).add(type);
        for (SideState side : sides) {
            side.addType();
        }
    }

    /**
     * Requirements are checked here rather than on register, so plugin and annotation registrations can come in any order.
     */
    public synchronized void freeze() {
        for (ModuleType<?, ?> type : types) {
            for (ModuleType<?, ?> required : type.declaredRequires()) {
                if (required.id() == null || typesById.get(required.id()) != required) {
                    throw new IllegalStateException(type.id() + " requires " + (required.id() == null ? "a module type" : required.id()) + " that was never registered");
                }
            }
            for (ModuleType<?, ?> used : type.uses()) {
                if (used.id() == null || typesById.get(used.id()) != used) {
                    throw new IllegalStateException(type.id() + " uses " + (used.id() == null ? "a module type" : used.id()) + " that was never registered");
                }
            }
            if (type.requireFields.length > 0) {
                resolveRequires(type);
            }
        }
        frozen = true;
    }

    public boolean isFrozen() {
        return frozen;
    }

    public List<ModuleType<?, ?>> types() {
        return Collections.unmodifiableList(types);
    }

    public ModuleType<?, ?> type(String id) {
        return typesById.get(id);
    }

    /**
     * Whether some module type is registered for exactly this module class.
     */
    public synchronized boolean hasType(Class<?> moduleClass) {
        List<ModuleType<?, ?>> found = typesByClass.get(moduleClass);
        return found != null && !found.isEmpty();
    }

    /**
     * The one module type registered for a module class.
     *
     * @throws IllegalStateException if the class has no module type, or several
     */
    public synchronized ModuleType<?, ?> typeOf(Class<? extends Module<?>> moduleClass) {
        List<ModuleType<?, ?>> found = typesByClass.get(moduleClass);
        if (found == null || found.isEmpty()) {
            throw new IllegalStateException(moduleClass.getName() + " has no registered module type");
        }
        if (found.size() > 1) {
            throw new IllegalStateException(moduleClass.getName() + " has several module types, so it can't pick one: " + found.stream().map(ModuleType::id).toList());
        }
        return found.get(0);
    }

    /**
     * The cached query for these module types. Modules that already exist are added to it. The same types in the same
     * order always give the same query.
     *
     * @param required the types a holder must have, in the order the tuples list their modules
     * @param without  the types a holder must not have
     */
    public synchronized Query query(List<ModuleType<?, ?>> required, List<ModuleType<?, ?>> without) {
        Query query = new Query(required, without);
        synchronized (queries) {
            Query existing = queries.find(query.key());
            if (existing != null) {
                return existing;
            }
            queries.add(query);
            if (query.requiredCount() > 0) {
                ModuleType<?, ?> first = query.required(0);
                for (Side side : new Side[]{Side.SERVER, Side.CLIENT}) {
                    state(side).types.get(first.index).forEach((Module<?> module) -> {
                        ModuleHolder holder = module.attachment.modules();
                        if (query.matches(holder)) {
                            query.index(side).put(holder, query.tuple(holder));
                        }
                    });
                }
            }
            return query;
        }
    }

    /**
     * A view of the tuples that have all of the module classes, for tests and tools.
     */
    public QueryView query(Side side, Class<?>... moduleClasses) {
        List<ModuleType<?, ?>> required = new ArrayList<>();
        for (Class<?> moduleClass : moduleClasses) {
            required.add(typeOf(castModuleClass(moduleClass)));
        }
        return new QueryView(query(required, List.of()), side);
    }

    @SuppressWarnings("unchecked")
    private static Class<? extends Module<?>> castModuleClass(Class<?> moduleClass) {
        return (Class<? extends Module<?>>) moduleClass;
    }

    public List<BehaviorKey<?>> behaviors() {
        return Collections.unmodifiableList(behaviors);
    }

    public AttachmentType<?, ?> attachmentType(String id) {
        return attachmentsById.get(id);
    }

    public List<AttachmentType<?, ?>> attachmentTypes() {
        return Collections.unmodifiableList(attachmentTypes);
    }

    SideState state(Side side) {
        return side == Side.NONE ? null : sides[side.ordinal()];
    }

    DataBuffer buffer(byte[] bytes) {
        return buffers.apply(bytes);
    }

    synchronized List<ModuleType<?, ?>> resolveRequires(ModuleType<?, ?> type) {
        return dependencies.resolveRequires(type);
    }

    /**
     * The module types a module of this type reaches through its {@link Requires} and {@link Parent} fields, and the ones
     * those reach in turn, without the type itself.
     *
     * @throws IllegalStateException if a {@code @Requires} field can't be resolved
     */
    public synchronized List<ModuleType<?, ?>> linkedTypes(ModuleType<?, ?> type) {
        return dependencies.linkedTypes(type);
    }

    public synchronized boolean subscribe(String modId, ModuleType<?, ?> type) {
        List<ModuleType<?, ?>> requires = type.requires();
        Set<String> set = subscribers.computeIfAbsent(type, key -> new LinkedHashSet<>());
        if (!set.add(modId)) {
            return false;
        }
        if (set.size() == 1) {
            for (ModuleType<?, ?> required : requires) {
                subscribe(requiredBy(type), required);
            }
            for (ModuleType<?, ?> parent : dependencies.parentTypes(type)) {
                subscribe(requiredBy(type), parent);
            }
            type.enabled = true;
            type.enabled();
            schedule(type);
        }
        return true;
    }

    public synchronized boolean subscribe(String modId, String typeId) {
        return subscribe(modId, require(typeId));
    }

    public synchronized boolean unsubscribe(String modId, ModuleType<?, ?> type) {
        Set<String> set = subscribers.get(type);
        if (set == null || !set.remove(modId)) {
            return false;
        }
        if (set.isEmpty()) {
            subscribers.remove(type);
            type.enabled = false;
            type.disabled();
            schedule(type);
            for (ModuleType<?, ?> required : type.requires()) {
                unsubscribe(requiredBy(type), required);
            }
            for (ModuleType<?, ?> parent : dependencies.parentTypes(type)) {
                unsubscribe(requiredBy(type), parent);
            }
        }
        return true;
    }

    public synchronized boolean unsubscribe(String modId, String typeId) {
        return unsubscribe(modId, require(typeId));
    }

    public static String requiredBy(ModuleType<?, ?> type) {
        return "required_by:" + type.id();
    }

    public static String usedBy(ModuleType<?, ?> type) {
        return "used_by:" + type.id();
    }

    /**
     * Subscribes the type's {@link ModuleType#uses} the first time a module of it is in use on the server.
     */
    void markUsed(Attachment attachment, ModuleType<?, ?> type) {
        if (type.inUse || type.uses().isEmpty() || !followUses || attachment.side() != Side.SERVER) {
            return;
        }
        synchronized (this) {
            if (type.inUse) {
                return;
            }
            type.inUse = true;
            for (ModuleType<?, ?> used : type.uses()) {
                subscribe(usedBy(type), used);
            }
        }
    }

    /**
     * Drops the subscriptions made for types in use, so they're made again once a module of the type next attaches.
     */
    public synchronized void releaseUses() {
        for (ModuleType<?, ?> type : types) {
            if (!type.inUse) {
                continue;
            }
            type.inUse = false;
            for (ModuleType<?, ?> used : type.uses()) {
                unsubscribe(usedBy(type), used);
            }
        }
    }

    /**
     * Whether modules in use subscribe their types' {@link ModuleType#uses}. Game tests turn it off to manage every
     * subscription themselves.
     */
    public void followUses(boolean follow) {
        this.followUses = follow;
    }

    public static String listenerId(String modId) {
        return "listener:" + modId;
    }

    private ModuleType<?, ?> require(String typeId) {
        ModuleType<?, ?> type = typesById.get(typeId);
        if (type == null) {
            throw new IllegalArgumentException("No module type " + typeId);
        }
        return type;
    }

    public synchronized Set<String> subscribers(ModuleType<?, ?> type) {
        Set<String> set = subscribers.get(type);
        return set == null ? Set.of() : Set.copyOf(set);
    }

    public boolean isEnabled(ModuleType<?, ?> type) {
        return type.enabled;
    }

    private void schedule(ModuleType<?, ?> type) {
        for (SideState side : sides) {
            synchronized (side.pending) {
                side.pending.add(type);
            }
        }
    }

    public void processPending(Side side) {
        SideState state = state(side);
        if (state == null) {
            return;
        }
        List<ModuleType<?, ?>> pending;
        synchronized (state.pending) {
            if (state.pending.isEmpty()) {
                return;
            }
            pending = new ArrayList<>(state.pending);
            state.pending.clear();
        }
        for (ModuleType<?, ?> type : pending) {
            if (type.enabled) {
                enable(side, state, type);
            } else {
                disable(state, type);
            }
        }
    }

    private <M extends Module<A>, A extends Attachment> void enable(Side side, SideState state, ModuleType<M, A> type) {
        Set<ModuleHolder> holders = state.dormantHolders.remove(type.id());
        if (holders != null) {
            for (ModuleHolder holder : new ArrayList<>(holders)) {
                if (holder.dormant().containsKey(type.id())) {
                    attachSafely(holder.attachment(), type);
                }
            }
        }
        if (type.autoAttaches()) {
            type.attachmentType().forEachLoaded(side, attachment -> {
                if (type.enabled && !attachment.modules().has(type) && type.accepts(attachment)) {
                    attachSafely(attachment, type);
                }
            });
        }
    }

    private void disable(SideState state, ModuleType<?, ?> type) {
        for (Module<?> module : state.types.get(type.index).snapshot()) {
            ModuleHolder holder = module.attachment.modules();
            holder.putDormant(type.id(), persistence.encode(module));
            persistence.trackDormant(type.id(), holder);
            remove(module, false);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    void attachSafely(Attachment attachment, ModuleType type) {
        if (attachment.attachmentType() != type.attachmentType()) {
            return;
        }
        try {
            attach(attachment, type);
        } catch (RuntimeException e) {
            errors.accept("Couldn't attach " + type.id() + ", any saved data stays dormant", e);
        }
    }

    public <M extends Module<A>, A extends Attachment> M get(A attachment, ModuleType<M, A> type) {
        return attachment.modules().get(type);
    }

    @SuppressWarnings("unchecked")
    public <M extends Module<A>, A extends Attachment> M attach(A attachment, ModuleType<M, A> type) {
        SystemScheduler.guardStructural();
        if (attachment.attachmentType() != type.attachmentType()) {
            throw new IllegalArgumentException(type.id() + " attaches to " + type.attachmentType().id() + ", not " + attachment.attachmentType().id());
        }
        if (!type.enabled) {
            throw new IllegalStateException(type.id() + " isn't enabled, a mod has to subscribe to it first");
        }
        ModuleHolder holder = attachment.modules();
        M existing = holder.get(type);
        if (existing != null) {
            return existing;
        }
        markUsed(attachment, type);
        dependencies.attachRequired(attachment, type);
        Module<?> parent = ModuleDependencies.parentOf(attachment, type);
        byte[] dormant = holder.takeDormant(type.id());
        if (dormant != null) {
            M module = (M) persistence.readSafely(attachment, type, dormant, specs.context(Encoding.KEYED), true);
            if (module == null) {
                throw new DataException(type.id() + " has saved data that can't be read, it was kept dormant");
            }
            return module;
        }
        M module = type.create();
        module.init(attachment, type, behaviors.size());
        ModuleDependencies.setParent(module, parent);
        install(attachment, type, module);
        dependencies.fillRequires(module);
        module.onAttach();
        if (module.snapshot != null) {
            module.snapshot = module.spec().snapshot(module.data());
        }
        fire(module, ModuleEvents.ATTACHED, null);
        return module;
    }

    /**
     * Puts a fixed module on the attachment, its {@code @Data} read from {@code values}. A fixed module is config shared
     * by everything the attachment stands for, such as a block type. It is never saved, synced or ticked, needs no
     * subscription, and can't be marked dirty. To change it, build a new attachment. Fields that can't be read are
     * added to {@code problems} and keep the factory's defaults, so {@code {}} or null gives the defaults.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public <M extends Module<A>, A extends Attachment> M fixed(A attachment, ModuleType<M, A> type, DataNode values, List<String> problems) {
        return fixed(attachment, type, module -> {
            if (values == null || !values.isObject() || values.entries().isEmpty()) {
                return;
            }
            DataContext context = specs.context(Encoding.KEYED).with(DataContext.PROBLEMS, problems);
            ((ModuleType) type).spec(module).update(TreeDataBuffer.reader(values), type.data(module), context);
        });
    }

    /**
     * Puts a fixed module on the attachment, set up in code by {@code configure} before it attaches. See
     * {@link #fixed(Attachment, ModuleType, DataNode, List)}.
     */
    public <M extends Module<A>, A extends Attachment> M fixed(A attachment, ModuleType<M, A> type, Consumer<M> configure) {
        M module = type.create();
        configure.accept(module);
        return fixedInstance(attachment, type, module);
    }

    /**
     * Puts a fixed module that was made in code on the attachment. The module must be new, never attached anywhere,
     * and of the type's class. See {@link #fixed(Attachment, ModuleType, DataNode, List)}.
     */
    public <M extends Module<A>, A extends Attachment> M fixedInstance(A attachment, ModuleType<M, A> type, M module) {
        if (attachment.attachmentType() != type.attachmentType()) {
            throw new IllegalArgumentException(type.id() + " attaches to " + type.attachmentType().id() + ", not " + attachment.attachmentType().id());
        }
        if (module.type() != null || module.getClass() != type.moduleClass()) {
            throw new IllegalArgumentException("A fixed " + type.id() + " must be a new " + type.moduleClass().getSimpleName() + ", not " + module);
        }
        ModuleHolder holder = attachment.modules();
        if (holder.has(type)) {
            throw new IllegalStateException(type.id() + " is already on this attachment");
        }
        module.init(attachment, type, behaviors.size());
        module.fixed = true;
        holder.set(type.index, module);
        module.attached = true;
        module.onAttach();
        return module;
    }

    public <M extends Module<A>, A extends Attachment> boolean detach(A attachment, ModuleType<M, A> type) {
        SystemScheduler.guardStructural();
        ModuleHolder holder = attachment.modules();
        holder.takeDormant(type.id());
        M module = holder.get(type);
        if (module == null) {
            return false;
        }
        remove(module, true);
        return true;
    }

    public void detachAll(Attachment attachment) {
        SystemScheduler.guardStructural();
        attachment.modules().forEach(module -> remove(module, true));
    }

    public void unload(Attachment attachment) {
        attachment.modules().forEach(module -> remove(module, false));
    }

    public int drop(Attachment attachment, DropPolicy policy) {
        SystemScheduler.guardStructural();
        int[] count = {0};
        attachment.modules().forEach(module -> {
            if (module.type.dropsOn(policy)) {
                remove(module, true);
                count[0]++;
            } else {
                ModuleAttachment children = module.childrenIfPresent();
                if (children != null) {
                    count[0] += drop(children, policy);
                }
            }
        });
        return count[0];
    }

    public void unloadSide(Side side) {
        SideState state = state(side);
        if (state == null) {
            return;
        }
        for (ModuleIndex index : state.types) {
            for (Module<?> module : index.snapshot()) {
                remove(module, false);
            }
        }
        state.dirty.clear();
        state.dormantHolders.clear();
    }

    public void applyRules(Attachment attachment) {
        for (ModuleType<?, ?> type : types) {
            if (type.enabled && type.autoAttaches() && type.attachmentType() == attachment.attachmentType()) {
                applyRule(attachment, type);
            }
        }
        for (AttachRule rule : rules) {
            if (!rule.appliesTo(attachment.attachmentType())) {
                continue;
            }
            try {
                rule.apply(attachment);
            } catch (RuntimeException e) {
                errors.accept("Attach rule " + rule + " failed on " + attachment, e);
            }
        }
    }

    /**
     * Adds a rule that runs wherever the types' auto-attach rules run. It can be added at any time.
     *
     * @return a handle that removes the rule when run
     */
    public Runnable addRule(AttachRule rule) {
        rules.add(rule);
        return () -> rules.remove(rule);
    }

    /**
     * Whether some added {@link AttachRule} may attach to attachments of this type.
     */
    public boolean hasRules(AttachmentType<?, ?> type) {
        for (AttachRule rule : rules) {
            if (rule.appliesTo(type)) {
                return true;
            }
        }
        return false;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void applyRule(Attachment attachment, ModuleType type) {
        if (!attachment.modules().has(type) && type.accepts(attachment)) {
            attachSafely(attachment, type);
        }
    }

    <M extends Module<A>, A extends Attachment> void install(A attachment, ModuleType<M, A> type, M module) {
        attachment.modules().set(type.index, module);
        module.attached = true;
        SideState state = state(attachment.side());
        if (state == null) {
            return;
        }
        state.types.get(type.index).add(module);
        for (BehaviorKey<?> behavior : type.behaviors) {
            state.behaviors.get(behavior.id()).add(module);
        }
        queries.installed(attachment.modules(), type, attachment.side());
        if (!type.synced) {
            return;
        }
        boolean fields = module.spec().watches(ModuleSync.watchedOn(attachment.side(), module));
        boolean entries = EntryWatch.applies(module, attachment.side());
        if (fields) {
            module.snapshot = module.spec().snapshot(module.data());
        }
        if (entries) {
            EntryWatch.capture(module);
        }
        if (fields || entries) {
            state.watchers.add(module);
        }
    }

    void remove(Module<?> module, boolean destroy) {
        if (!module.attached) {
            return;
        }
        if (destroy) {
            module.attachment.modules().forEach(other -> {
                if (other != module && ModuleDependencies.requiresField(other.type, module.type)) {
                    remove(other, true);
                }
            });
        }
        ModuleAttachment children = module.childrenIfPresent();
        if (children != null) {
            children.modules().forEach(child -> remove(child, destroy));
        }
        if (destroy) {
            module.onDetach();
            fire(module, ModuleEvents.DETACHED, null);
        } else {
            module.onUnload();
            fire(module, ModuleEvents.UNLOADED, null);
        }
        module.attached = false;
        ModuleDependencies.clearDependencies(module);
        module.attachment.modules().set(module.type.index, null);
        SideState state = state(module.attachment.side());
        if (state == null) {
            return;
        }
        state.types.get(module.type.index).remove(module);
        for (BehaviorKey<?> behavior : module.type.behaviors) {
            state.behaviors.get(behavior.id()).remove(module);
        }
        state.watchers.remove(module);
        module.queued = false;
        queries.removed(module.attachment.modules(), module.type, module.attachment.side());
    }

    public void save(Attachment attachment, DataBuffer buffer, DataContext context) {
        persistence.save(attachment, buffer, context);
    }

    public int countSaved(Attachment attachment, Predicate<ModuleType<?, ?>> filter) {
        return persistence.countSaved(attachment, filter);
    }

    public void save(Attachment attachment, DataBuffer buffer, DataContext context, Predicate<ModuleType<?, ?>> filter) {
        persistence.save(attachment, buffer, context, filter);
    }

    public void load(Attachment attachment, DataBuffer buffer, DataContext context) {
        persistence.load(attachment, buffer, context);
    }

    public void saveStatics(DataBuffer buffer, DataContext context) {
        persistence.saveStatics(buffer, context);
    }

    public void loadStatics(DataBuffer buffer, DataContext context) {
        persistence.loadStatics(buffer, context);
    }

    public <B extends Behavior> void forEach(Side side, BehaviorKey<B> behavior, Consumer<B> action) {
        SideState state = state(side);
        if (state != null) {
            state.behaviors.get(behavior.id()).forEach(action);
        }
    }

    public <M extends Module<?>> void forEach(Side side, ModuleType<M, ?> type, Consumer<M> action) {
        SideState state = state(side);
        if (state != null) {
            state.types.get(type.index).forEach(action);
        }
    }

    public int count(Side side, ModuleType<?, ?> type) {
        SideState state = state(side);
        return state == null ? 0 : state.types.get(type.index).size();
    }

    public int count(Side side, BehaviorKey<?> behavior) {
        SideState state = state(side);
        return state == null ? 0 : state.behaviors.get(behavior.id()).size();
    }


    void markDirty(Module<?> module, int index) {
        sync.markDirty(module, index);
    }

    void markKey(Module<?> module, int index, Object key, boolean removed) {
        sync.markKey(module, index, key, removed);
    }

    /**
     * Advances the flush clock of a side by one tick, which paces send intervals and diff intervals. Call it once per
     * game tick before the flushes. Until it is first called for a side, every flush advances the clock itself.
     */
    public void tick(Side side) {
        sync.tick(side);
    }

    public void flushDirty(Side side, DirtyConsumer consumer) {
        sync.flushDirty(side, consumer);
    }

    /**
     * Like {@link #flushDirty(Side, DirtyConsumer)}, but only for the modules {@code only} accepts. The others keep their
     * dirty fields for the next flush.
     */
    public void flushDirty(Side side, Predicate<Module<?>> only, DirtyConsumer consumer) {
        sync.flushDirty(side, only, consumer);
    }

    public void acceptRemote(Module<?> module, BitSet fields) {
        sync.acceptRemote(module, fields);
    }

    /**
     * Resets the synced fields among {@code fields} to what a new module of the type starts with, as when a server stops
     * tracking them for this client. Fires {@link ModuleEvents#SYNCED} for them like a received sync.
     */
    public void resetFields(Module<?> module, BitSet fields) {
        sync.resetFields(module, fields);
    }

    public void writeLocator(DataBuffer buffer, Module<?> module, DataContext context) {
        sync.writeLocator(buffer, module, context);
    }

    public void writeTarget(DataBuffer buffer, Attachment attachment, ModuleType<?, ?> type, DataContext context) {
        sync.writeTarget(buffer, attachment, type, context);
    }

    public Target readTarget(DataBuffer buffer, Side side, DataContext context) {
        return sync.readTarget(buffer, side, context);
    }

    public Module<?> readLocator(DataBuffer buffer, Side side, DataContext context) {
        return sync.readLocator(buffer, side, context);
    }

    public record Target(Attachment attachment, ModuleType<?, ?> type) {
    }

    static final class SideState {

        final List<ModuleIndex> behaviors = new ArrayList<>();
        final List<ModuleIndex> types = new ArrayList<>();
        final ModuleIndex watchers = new ModuleIndex(1);
        final List<Module<?>> dirty = new ArrayList<>();
        long tick;
        boolean ticked;
        final Set<ModuleType<?, ?>> pending = new LinkedHashSet<>();
        final Map<String, Set<ModuleHolder>> dormantHolders = new HashMap<>();

        void addBehavior(BehaviorKey<?> key) {
            behaviors.add(new ModuleIndex(key.slot()));
        }

        void addType() {
            types.add(new ModuleIndex(0));
        }
    }
}
