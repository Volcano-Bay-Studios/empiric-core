package xyz.volcanobay.empiric.core.system;

import xyz.volcanobay.empiric.core.EmpiricEngine;
import xyz.volcanobay.empiric.core.attachment.Attachment;
import xyz.volcanobay.empiric.core.module.*;
import xyz.volcanobay.empiric.core.module.Module;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * Runs {@link EmpiricSystem} classes over modules. Systems are added before {@link #build()}, which validates them and
 * plans the order. The platform then calls {@link #run} once per phase, normally every tick.
 * <p>
 * Units that touch the same modules or resources run one after the other in registration order. The rest run in
 * the same wave, on worker threads when the unit isn't pinned to the main thread. Structural changes made by
 * units are collected in command buffers and applied on the calling thread after each wave.
 * <p>
 * The thread that calls {@link #run} counts as the main thread.
 */
public final class SystemScheduler {

    private static final AtomicInteger RUNNING = new AtomicInteger();
    private static final ThreadLocal<SystemUnit> CURRENT = new ThreadLocal<>();

    private final EmpiricEngine engine;
    private final Resources resources = new Resources();
    private final List<Class<?>> pinTypes = new ArrayList<>();
    private final List<Entry> entries = new ArrayList<>();
    private final Map<String, Plan> plans = new LinkedHashMap<>();
    private SystemExecutor executor = Boolean.getBoolean("empiric.sequential") ? new SequentialExecutor() : new ForkJoinExecutor();
    private boolean devMode = Boolean.getBoolean("empiric.dev");
    private int batchSize = 256;
    private boolean built;

    public SystemScheduler(EmpiricEngine engine) {
        this.engine = engine;
    }

    /**
     * Whether any scheduler is running a phase.
     */
    public static boolean isRunning() {
        return RUNNING.get() > 0;
    }

    public EmpiricEngine engine() {
        return engine;
    }

    public Resources resources() {
        return resources;
    }

    /**
     * Pins every unit with a parameter of these types, or subtypes, to the main thread. Platforms use it for types that
     * can only be touched on their main thread. Call it before {@link #build()}.
     */
    public synchronized void pin(Class<?>... types) {
        pinTypes.addAll(Arrays.asList(types));
    }

    public synchronized List<Class<?>> pinTypes() {
        return List.copyOf(pinTypes);
    }

    /**
     * How many tuples one batch of a parallel unit covers. Defaults to 256.
     */
    public void batchSize(int batchSize) {
        this.batchSize = Math.max(1, batchSize);
    }

    public void executor(SystemExecutor executor) {
        this.executor = executor;
    }

    /**
     * Turns on the extra checks that platforms only run in development. Direct structural changes and undeclared
     * writes from parallel units always throw. Defaults to the system property {@code empiric.dev}.
     */
    public void devMode(boolean devMode) {
        this.devMode = devMode;
    }

    public boolean isDevMode() {
        return devMode;
    }

    /**
     * Adds a system, which has to have {@link EmpiricSystem}. Its id is the annotation value, or the class name in snake
     * case.
     * <p>
     * Every side the system runs on gets its own instance, so its fields are never touched by two threads. The first
     * side uses this instance and the others are made with the class's no-argument constructor.
     *
     * @throws IllegalStateException if the scheduler is already built, or the id is taken
     */
    public void add(Object system) {
        add(system, null);
    }

    public void add(Object system, String id) {
        Class<?> type = system.getClass();
        add(type, firstThen(system, () -> construct(type)), id);
    }

    /**
     * Adds a system made by the factory, which is called once for each side the system runs on.
     */
    public synchronized void add(Class<?> type, Supplier<?> factory, String id) {
        if (built) {
            throw new IllegalStateException("Systems have to be added before the scheduler is built, " + type.getName() + " came too late");
        }
        EmpiricSystem annotation = type.getAnnotation(EmpiricSystem.class);
        if (annotation == null) {
            throw new IllegalArgumentException(type.getName() + " has no @EmpiricSystem");
        }
        String resolved = id != null ? id : annotation.value().isEmpty() ? snakeCase(type.getSimpleName()) : annotation.value();
        for (Entry entry : entries) {
            if (entry.id.equals(resolved)) {
                throw new IllegalStateException("There already is a system with the id " + resolved);
            }
        }
        entries.add(new Entry(type, factory, resolved, annotation));
    }

    private static Supplier<Object> firstThen(Object first, Supplier<Object> rest) {
        AtomicBoolean used = new AtomicBoolean();
        return () -> {
            if (used.compareAndSet(false, true)) {
                return first;
            }
            return rest.get();
        };
    }

    private static Object construct(Class<?> type) {
        try {
            Constructor<?> constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
            return constructor.newInstance();
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException(type.getName() + " runs on more than one side, so it needs a no-argument constructor to make one instance per side, or add it with a factory", e);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Can't make an instance of " + type.getName() + " for another side", e);
        }
    }

    public synchronized boolean isBuilt() {
        return built;
    }

    /**
     * Validates every system, builds the queries, and plans the order and the waves. It runs at the end of the
     * engine's bootstrap, and on the first {@link #run} if that didn't happen.
     *
     * @throws IllegalStateException for any invalid system, naming the method and parameter, and for order cycles
     */
    public synchronized void build() {
        if (built) {
            return;
        }
        ModuleSystem modules = engine.modules();
        Map<String, Entry> byId = new HashMap<>();
        for (Entry entry : entries) {
            byId.put(entry.id, entry);
        }
        List<SystemUnit> all = new ArrayList<>();
        for (Entry entry : entries) {
            List<Method> methods = methodsOf(entry.type);
            Set<String> executeNames = new HashSet<>();
            for (Method method : methods) {
                if (method.isAnnotationPresent(Execute.class) && method.isAnnotationPresent(OnMutate.class)) {
                    throw new IllegalStateException(entry.id + "#" + method.getName() + " can't be both @Execute and @OnMutate");
                }
                if (method.isAnnotationPresent(Execute.class) && !executeNames.add(method.getName())) {
                    throw new IllegalStateException("Two @Execute methods are named " + entry.id + "#" + method.getName());
                }
            }
            Set<Side> sides = EnumSet.noneOf(Side.class);
            for (Side side : entry.annotation.sides()) {
                if (side == Side.NONE) {
                    throw new IllegalStateException(entry.id + " can't run on side NONE");
                }
                if (!sides.add(side)) {
                    continue;
                }
                Object system = entry.factory.get();
                if (!entry.type.isInstance(system)) {
                    throw new IllegalStateException("The factory for " + entry.id + " made a " + system.getClass().getName() + " instead of a " + entry.type.getName());
                }
                for (Method method : methods) {
                    if (method.isAnnotationPresent(Execute.class)) {
                        int shared = sharedParameter(modules, entry.id, method);
                        if (shared < 0) {
                            all.add(unit(UnitTemplate.parse(this, system, method, entry.id, false), entry, side, all.size()));
                            continue;
                        }
                        Class<?> wanted = method.getParameterTypes()[shared];
                        for (ModuleType<?, ?> type : modules.types()) {
                            if (wanted.isAssignableFrom(type.moduleClass())) {
                                all.add(unit(UnitTemplate.parse(this, system, method, entry.id, false, shared, type), entry, side, all.size()));
                            }
                        }
                    } else if (method.isAnnotationPresent(OnMutate.class)) {
                        registerMutate(entry, system, side, method);
                    }
                }
            }
        }
        Map<String, List<SystemUnit>> grouped = new LinkedHashMap<>();
        for (SystemUnit unit : all) {
            grouped.computeIfAbsent(key(unit.side(), unit.phase()), key -> new ArrayList<>()).add(unit);
        }
        for (Map.Entry<String, List<SystemUnit>> group : grouped.entrySet()) {
            plans.put(group.getKey(), plan(group.getValue(), byId));
        }
        built = true;
    }

    private SystemUnit unit(UnitTemplate template, Entry entry, Side side, int registration) {
        ModuleSystem modules = engine.modules();
        template.addLinkedTypes(modules);
        Query query = template.required.isEmpty() ? null : modules.query(template.required, template.without);
        return new SystemUnit(this, template, query, entry.id, entry.annotation.group(), entry.annotation.phase(), side, registration);
    }

    /**
     * The parameter that stands for several module types, or -1. That is an interface, or a module class that has no
     * module type of its own, which no other parameter kind claims. The method then runs as one unit per registered
     * module type whose class is that type, and the parameter has to be its only module.
     */
    private static int sharedParameter(ModuleSystem modules, String systemId, Method method) {
        int shared = -1;
        boolean otherModules = false;
        Parameter[] parameters = method.getParameters();
        for (int i = 0; i < parameters.length; i++) {
            Parameter parameter = parameters[i];
            Class<?> type = parameter.getType();
            if (parameter.isAnnotationPresent(Resource.class) || parameter.isAnnotationPresent(DeltaTime.class) || type == CommandBuffer.class
                    || type.isPrimitive() || Attachment.class.isAssignableFrom(type)) {
                continue;
            }
            boolean module = Module.class.isAssignableFrom(type);
            if (module && modules.hasType(type)) {
                otherModules = true;
                continue;
            }
            if (!type.isInterface() && !(module && Modifier.isAbstract(type.getModifiers()))) {
                continue;
            }
            if (shared >= 0) {
                throw new IllegalStateException(systemId + "#" + method.getName() + " takes two parameters that stand for several module types");
            }
            shared = i;
        }
        if (shared >= 0 && otherModules) {
            throw new IllegalStateException(systemId + "#" + method.getName() + " takes a parameter that stands for several module types, so it can't take other modules");
        }
        return shared;
    }

    private static List<Method> methodsOf(Class<?> type) {
        Map<String, Method> found = new HashMap<>();
        for (Class<?> cls = type; cls != null && cls != Object.class; cls = cls.getSuperclass()) {
            for (Method method : cls.getDeclaredMethods()) {
                if (method.isAnnotationPresent(Execute.class) || method.isAnnotationPresent(OnMutate.class)) {
                    found.putIfAbsent(method.getName() + method.getParameterCount(), method);
                }
            }
        }
        List<Method> methods = new ArrayList<>(found.values());
        methods.sort(Comparator.comparing(Method::getName).thenComparing(Method::getParameterCount));
        return methods;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void registerMutate(Entry entry, Object system, Side side, Method method) {
        UnitTemplate template = UnitTemplate.parse(this, system, method, entry.id, true);
        ModuleType type = template.required.get(0);
        if (!type.synced()) {
            throw new IllegalStateException(template.id + " has @OnMutate on " + type.id() + ", which isn't synced, so it would never fire. Make the module class implement SyncBehavior");
        }
        String[] fields = method.getAnnotation(OnMutate.class).value();
        int[] indexes = new int[fields.length];
        for (int i = 0; i < fields.length; i++) {
            try {
                indexes[i] = engine.specs().objectSpec(type.moduleClass()).syncIndex(fields[i]);
            } catch (RuntimeException e) {
                throw new IllegalStateException(template.id + " watches " + fields[i] + ": " + e.getMessage(), e);
            }
        }
        ModuleEventListener<Module<?>, SyncedFields> listener = (module, changed) -> {
            if (module.side() != side) {
                return;
            }
            boolean matches = indexes.length == 0;
            for (int index : indexes) {
                matches |= changed.fields().get(index);
            }
            if (matches) {
                template.invokeFor(module, resources);
            }
        };
        type.listen(template.id, ModuleEvents.CHANGED, listener);
    }

    private Plan plan(List<SystemUnit> units, Map<String, Entry> byId) {
        Map<SystemUnit, Set<SystemUnit>> before = new HashMap<>();
        Map<SystemUnit, Set<SystemUnit>> after = new HashMap<>();
        Map<String, List<SystemUnit>> bySystem = new HashMap<>();
        for (SystemUnit unit : units) {
            before.put(unit, new HashSet<>());
            after.put(unit, new HashSet<>());
            bySystem.computeIfAbsent(unit.systemId(), key -> new ArrayList<>()).add(unit);
        }
        for (SystemUnit unit : units) {
            EmpiricSystem annotation = byId.get(unit.systemId()).annotation;
            for (String reference : annotation.before()) {
                for (SystemUnit later : bySystem.getOrDefault(resolve(reference, unit.systemId(), byId), List.of())) {
                    after.get(unit).add(later);
                    before.get(later).add(unit);
                }
            }
            for (String reference : annotation.after()) {
                for (SystemUnit earlier : bySystem.getOrDefault(resolve(reference, unit.systemId(), byId), List.of())) {
                    after.get(earlier).add(unit);
                    before.get(unit).add(earlier);
                }
            }
        }
        PriorityQueue<SystemUnit> ready = new PriorityQueue<>(Comparator.comparingInt(SystemUnit::registration));
        Map<SystemUnit, Integer> waiting = new HashMap<>();
        for (SystemUnit unit : units) {
            waiting.put(unit, before.get(unit).size());
            if (before.get(unit).isEmpty()) {
                ready.add(unit);
            }
        }
        List<SystemUnit> ordered = new ArrayList<>();
        while (!ready.isEmpty()) {
            SystemUnit unit = ready.poll();
            ordered.add(unit);
            for (SystemUnit next : after.get(unit)) {
                int remaining = waiting.merge(next, -1, Integer::sum);
                if (remaining == 0) {
                    ready.add(next);
                }
            }
        }
        if (ordered.size() < units.size()) {
            Set<SystemUnit> stuck = new HashSet<>(units);
            stuck.removeAll(ordered);
            throw new IllegalStateException("The system order has a cycle: " + describeCycle(stuck, before));
        }
        List<List<SystemUnit>> waves = new ArrayList<>();
        for (int i = 0; i < ordered.size(); i++) {
            SystemUnit unit = ordered.get(i);
            int wave = 0;
            for (int j = 0; j < i; j++) {
                SystemUnit earlier = ordered.get(j);
                if (before.get(unit).contains(earlier) || unit.conflictsWith(earlier)) {
                    wave = Math.max(wave, earlier.wave() + 1);
                }
            }
            unit.wave(wave);
            while (waves.size() <= wave) {
                waves.add(new ArrayList<>());
            }
            waves.get(wave).add(unit);
        }
        return new Plan(ordered, waves);
    }

    private static String describeCycle(Set<SystemUnit> stuck, Map<SystemUnit, Set<SystemUnit>> before) {
        SystemUnit start = stuck.iterator().next();
        List<SystemUnit> path = new ArrayList<>();
        SystemUnit current = start;
        while (!path.contains(current)) {
            path.add(current);
            SystemUnit next = null;
            for (SystemUnit candidate : before.get(current)) {
                if (stuck.contains(candidate) && (next == null || candidate.registration() < next.registration())) {
                    next = candidate;
                }
            }
            current = next;
        }
        List<SystemUnit> cycle = path.subList(path.indexOf(current), path.size());
        List<String> names = new ArrayList<>();
        for (SystemUnit unit : cycle) {
            names.add(unit.systemId());
        }
        Collections.reverse(names);
        names.add(names.get(0));
        return String.join(" -> ", names);
    }

    private static String resolve(String reference, String ownerId, Map<String, Entry> byId) {
        if (byId.containsKey(reference)) {
            return reference;
        }
        int colon = ownerId.indexOf(':');
        if (reference.indexOf(':') < 0) {
            if (colon >= 0 && byId.containsKey(ownerId.substring(0, colon + 1) + reference)) {
                return ownerId.substring(0, colon + 1) + reference;
            }
            String found = null;
            for (String id : byId.keySet()) {
                if (id.endsWith(":" + reference)) {
                    if (found != null) {
                        throw new IllegalStateException(ownerId + " names " + reference + ", which matches both " + found + " and " + id);
                    }
                    found = id;
                }
            }
            if (found != null) {
                return found;
            }
        }
        throw new IllegalStateException(ownerId + " is ordered against " + reference + ", which isn't a registered system");
    }

    private static String key(Side side, String phase) {
        return side.name() + "/" + phase;
    }

    /**
     * Runs every wave of the phase for the side, on the calling thread and the executor, and applies the command
     * buffers after each wave. Builds the scheduler first if needed.
     *
     * @param deltaTime what {@link DeltaTime} parameters get, in whatever unit the platform uses
     * @throws RuntimeException the first exception a unit threw, once its wave is done
     */
    public void run(Side side, String phase, double deltaTime) {
        if (side == Side.NONE) {
            throw new IllegalArgumentException("Systems can't run on side NONE");
        }
        if (!built) {
            build();
        }
        Plan plan = plans.get(key(side, phase));
        if (plan == null) {
            return;
        }
        RUNNING.incrementAndGet();
        try {
            for (List<SystemUnit> wave : plan.waves) {
                runWave(wave, deltaTime);
            }
        } finally {
            RUNNING.decrementAndGet();
        }
    }

    private void runWave(List<SystemUnit> wave, double deltaTime) {
        List<Batch> batches = new ArrayList<>();
        List<Runnable> tasks = new ArrayList<>();
        List<Batch> inline = new ArrayList<>();
        List<Batch> pinned = new ArrayList<>();
        for (SystemUnit unit : wave) {
            Object[] constants = unit.template().prepare(resources, unit.side(), deltaTime);
            if (!unit.isParallel()) {
                Batch batch = new Batch(unit, null, 0, 0, constants);
                batches.add(batch);
                pinned.add(batch);
                continue;
            }
            if (unit.query() == null) {
                Batch batch = new Batch(unit, null, 0, 0, constants);
                batches.add(batch);
                inline.add(batch);
                continue;
            }
            QueryIndex index = unit.query().index(unit.side());
            int size = index.size();
            Module<?>[][] tuples = index.tuples();
            if (size <= batchSize) {
                if (size > 0) {
                    Batch batch = new Batch(unit, tuples, 0, size, constants);
                    batches.add(batch);
                    inline.add(batch);
                }
                continue;
            }
            for (int from = 0; from < size; from += batchSize) {
                Batch batch = new Batch(unit, tuples, from, Math.min(size, from + batchSize), constants);
                batches.add(batch);
                tasks.add(batch);
            }
        }
        Runnable await = tasks.isEmpty() ? null : executor.start(tasks);
        for (Batch batch : inline) {
            batch.run();
        }
        if (await != null) {
            await.run();
        }
        for (Batch batch : pinned) {
            batch.run();
        }
        for (Batch batch : batches) {
            if (batch.buffer != null && batch.failure == null) {
                batch.buffer.apply();
            }
        }
        for (SystemUnit unit : wave) {
            unit.finishRun();
        }
        throwFirstFailure(batches);
    }

    private static void throwFirstFailure(List<Batch> batches) {
        for (Batch batch : batches) {
            if (batch.failure instanceof RuntimeException exception) {
                throw exception;
            }
            if (batch.failure instanceof Error error) {
                throw error;
            }
            if (batch.failure != null) {
                throw new IllegalStateException(batch.failure);
            }
        }
    }

    /**
     * The tuples that have all of the module classes, for tests and tools.
     */
    public QueryView query(Side side, Class<?>... moduleClasses) {
        return engine.modules().query(side, moduleClasses);
    }

    /**
     * What an inspector shows for the units on the side, in the order they are planned. Builds the scheduler first if
     * needed.
     */
    public List<UnitInfo> describe(Side side) {
        if (!built) {
            build();
        }
        List<String> typeIds = new ArrayList<>();
        for (ModuleType<?, ?> type : engine.modules().types()) {
            typeIds.add(type.id());
        }
        List<UnitInfo> infos = new ArrayList<>();
        for (Map.Entry<String, Plan> entry : plans.entrySet()) {
            for (SystemUnit unit : entry.getValue().ordered) {
                if (unit.side() == side) {
                    infos.add(unit.info(typeIds));
                }
            }
        }
        return infos;
    }

    /**
     * The unit running on the current thread, or null. Platform guards use it to refuse unsafe calls from worker
     * threads.
     */
    public static SystemUnit currentUnit() {
        return CURRENT.get();
    }

    static SystemUnit enter(SystemUnit unit) {
        SystemUnit previous = CURRENT.get();
        CURRENT.set(unit);
        return previous;
    }

    static void leave(SystemUnit previous) {
        if (previous == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(previous);
        }
    }

    /**
     * Throws if a parallel unit is running on this thread. Called by attach, detach and destroy.
     */
    public static void guardStructural() {
        if (!isRunning()) {
            return;
        }
        SystemUnit unit = CURRENT.get();
        if (unit != null && unit.isParallel()) {
            throw new IllegalStateException(unit.id() + " attached/detached directly during a parallel wave; use the CommandBuffer parameter");
        }
    }

    /**
     * Throws if a parallel unit marks a module dirty without having it as a write parameter.
     */
    public static void guardMark(Module<?> module) {
        if (!isRunning()) {
            return;
        }
        SystemUnit unit = CURRENT.get();
        if (unit != null && unit.isParallel() && module.type() != null && !unit.writes(module.type().index())) {
            throw new IllegalStateException(unit.id() + " marked " + module.type().id() + " dirty, but only writes the modules it takes without @Read");
        }
    }

    public static String snakeCase(String name) {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (Character.isUpperCase(c)) {
                boolean afterLower = i > 0 && (Character.isLowerCase(name.charAt(i - 1)) || Character.isDigit(name.charAt(i - 1)));
                boolean endsAcronym = i > 0 && Character.isUpperCase(name.charAt(i - 1)) && i + 1 < name.length() && Character.isLowerCase(name.charAt(i + 1));
                if (afterLower || endsAcronym) {
                    builder.append('_');
                }
                builder.append(Character.toLowerCase(c));
            } else {
                builder.append(c);
            }
        }
        return builder.toString();
    }

    private record Entry(Class<?> type, Supplier<?> factory, String id, EmpiricSystem annotation) {

    }

    private record Plan(List<SystemUnit> ordered, List<List<SystemUnit>> waves) {
    }

    private static final class Batch implements Runnable {

        private final SystemUnit unit;
        private final Object[] constants;
        private final CommandBuffer buffer;
        private Module<?>[][] tuples;
        private int from;
        private int to;
        private volatile Throwable failure;

        private Batch(SystemUnit unit, Module<?>[][] tuples, int from, int to, Object[] constants) {
            this.unit = unit;
            this.tuples = tuples;
            this.from = from;
            this.to = to;
            this.constants = constants;
            this.buffer = unit.template().needsBuffer ? new CommandBuffer(unit.scheduler().engine().modules()) : null;
        }

        @Override
        public void run() {
            try {
                if (tuples == null && unit.query() != null) {
                    QueryIndex index = unit.query().index(unit.side());
                    tuples = Arrays.copyOf(index.tuples(), index.size());
                    from = 0;
                    to = tuples.length;
                }
                unit.execute(tuples, from, to, constants, buffer);
            } catch (Throwable e) {
                failure = e;
            }
        }
    }
}
