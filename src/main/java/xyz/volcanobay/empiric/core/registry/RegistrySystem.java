package xyz.volcanobay.empiric.core.registry;

import org.objectweb.asm.Type;
import xyz.volcanobay.empiric.core.registry.ScanResult.ScannedClass;
import xyz.volcanobay.empiric.core.registry.ScanResult.ScannedElement;
import xyz.volcanobay.empiric.core.registry.ScanResult.ScannedMethod;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.annotation.Annotation;
import java.lang.reflect.*;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Registers the entries that scans found, in an order that respects what they need from each other.
 * <p>
 * Bind every adapter, then add scans and call {@link #run}. The first run routes every entry of every scan to an
 * adapter, so a missing adapter or a bad id fails there. Each entry is registered once, by the first run whose
 * filter accepts its adapter. Reflection is only used during this startup registration.
 */
public final class RegistrySystem {

    private static final System.Logger LOGGER = System.getLogger("empiric-core");

    private final Map<String, RegistrationAdapter<Object>> adapters = new LinkedHashMap<>();
    private final Set<RegistrationAdapter<?>> core = Collections.newSetFromMap(new IdentityHashMap<>());
    private final List<RegistrationEntry> entries = new ArrayList<>();
    private final List<RegistrationEntry> dynamicEntries = new ArrayList<>();
    private final Map<String, Set<String>> claimedIds = new HashMap<>();
    private final Set<Member> claimedMembers = new HashSet<>();
    private final Map<RegistrationAdapter<?>, List<Runnable>> deferred = new IdentityHashMap<>();
    private final List<ScanResult> pending = new ArrayList<>();
    private final Map<String, ScannedClass> classes = new HashMap<>();
    private final Map<String, List<ScannedMethod>> methodsByClass = new HashMap<>();
    private final Map<String, ClassLoader> loaders = new HashMap<>();
    private final List<ScannedElement> queued = new ArrayList<>();
    private final Set<String> checkedDefinitions = new HashSet<>();
    private final List<Unresolved> unresolved = new ArrayList<>();
    private final DefaultPlatform defaultPlatform = new DefaultPlatform();
    private final Injection injection = new Injection(this);
    private ScanResult known = new ScanResult(List.of(), List.of(), List.of());
    private RegistrationPlatform platform = defaultPlatform;
    private Predicate<RegistrationAdapter<?>> currentWhich;

    /**
     * Binds an adapter that isn't a core one.
     */
    public <T> void bindAdapter(RegistrationAdapter<T> adapter) {
        bindAdapter(adapter, false);
    }

    /**
     * Binds an adapter. Core adapters are the ones {@link xyz.volcanobay.empiric.core.EmpiricEngine} runs while it
     * bootstraps.
     *
     * @throws IllegalStateException if another adapter has the same registry
     */
    @SuppressWarnings("unchecked")
    public synchronized <T> void bindAdapter(RegistrationAdapter<T> adapter, boolean isCore) {
        if (adapters.putIfAbsent(adapter.registry(), (RegistrationAdapter<Object>) adapter) != null) {
            throw new IllegalStateException("The registry " + adapter.registry() + " already has an adapter");
        }
        if (isCore) {
            core.add(adapter);
        }
    }

    /**
     * Routes the entries that name a registry no adapter was bound for, once {@link RegistrationPlatform#adapterFor}
     * can supply it. Call it when a registry that another mod creates may exist now. Entries that still name an
     * unknown registry keep waiting. Run the adapters afterwards to register what was resolved.
     */
    public synchronized void resolvePending() {
        List<Unresolved> waiting = new ArrayList<>(unresolved);
        unresolved.clear();
        int done = 0;
        try {
            for (Unresolved entry : waiting) {
                buildEntry(entry.element(), entry.owner());
                done++;
            }
        } finally {
            unresolved.addAll(waiting.subList(done, waiting.size()));
        }
    }

    /**
     * The ids of the registries that entries name and that have no adapter yet.
     */
    public synchronized Set<String> unresolvedRegistries() {
        Set<String> registries = new LinkedHashSet<>();
        for (Unresolved entry : unresolved) {
            registries.add(text(entry.element().values(), "registry"));
        }
        return registries;
    }

    /**
     * @throws IllegalStateException if an entry still names a registry that has no adapter
     */
    public synchronized void requireResolved() {
        if (unresolved.isEmpty()) {
            return;
        }
        List<String> problems = new ArrayList<>();
        for (Unresolved entry : unresolved) {
            problems.add(whatOf(entry.element()) + " names the unknown registry " + text(entry.element().values(), "registry"));
        }
        throw new IllegalStateException("There is no adapter for these registries: " + String.join(", ", problems));
    }

    public synchronized boolean isCore(RegistrationAdapter<?> adapter) {
        return core.contains(adapter);
    }

    public synchronized void platform(RegistrationPlatform platform) {
        this.platform = platform;
    }

    public synchronized void addScan(ScanResult result) {
        pending.add(result);
    }

    /**
     * Scans the code of the anchor class, which is the directory or jar it was loaded from, limited to its package
     * and subpackages. The scanned classes are loaded with the anchor's class loader.
     */
    public void scan(Class<?> anchor, String defaultNamespace) {
        ScanResult result;
        try {
            Path root = Path.of(anchor.getProtectionDomain().getCodeSource().getLocation().toURI());
            ClassScanner scanner = new ClassScanner();
            scanner.scan(root, anchor.getPackageName(), defaultNamespace);
            result = scanner.result();
        } catch (URISyntaxException e) {
            throw new IllegalStateException("Can't find the code of " + anchor.getName(), e);
        }
        synchronized (this) {
            for (ScannedClass scanned : result.classes()) {
                loaders.put(scanned.name(), anchor.getClassLoader());
            }
            addScan(result);
        }
    }

    /**
     * Every entry found so far, including ones that are registered already.
     */
    public synchronized Collection<RegistrationEntry> entries() {
        List<RegistrationEntry> all = new ArrayList<>(entries);
        all.addAll(dynamicEntries);
        return Collections.unmodifiableList(all);
    }

    /**
     * Registers the entries whose adapter the filter accepts and that weren't registered yet.
     *
     * @throws IllegalStateException for bad entries, for cycles, and for entries that need entries that are only
     *                               registered later. Take those as {@code Ref<T>} or {@code Supplier<T>}.
     */
    public synchronized void run(Predicate<RegistrationAdapter<?>> which) {
        run(which, true);
    }

    /**
     * Like {@link #run(Predicate)}, and {@link RegisterCallback} methods only run when {@code callbacks} is true. The
     * engine holds them back until its last run so they see every registry filled.
     */
    public synchronized void run(Predicate<RegistrationAdapter<?>> which, boolean callbacks) {
        prepare();
        currentWhich = which;
        try {
            flushDeferred(which);
            List<RegistrationEntry> batch = new ArrayList<>();
            for (RegistrationEntry entry : entries) {
                if (!entry.submitted && (entry.adapter == null ? callbacks : which.test(entry.adapter))) {
                    batch.add(entry);
                }
            }
            for (RegistrationEntry entry : sort(batch)) {
                entry.submitted = true;
                if (entry.source() == RegistrationEntry.Kind.CALLBACK) {
                    invokeCallback(entry);
                } else {
                    entry.adapter.register(entry, supplierOf(entry));
                }
            }
        } finally {
            currentWhich = null;
        }
    }

    Injection injection() {
        return injection;
    }

    List<RegistrationEntry> injectable() {
        List<RegistrationEntry> result = new ArrayList<>();
        for (RegistrationEntry entry : entries) {
            if (entry.source() != RegistrationEntry.Kind.CALLBACK) {
                result.add(entry);
            }
        }
        return result;
    }

    String infer(String id, String namespace, String what) {
        if (id.indexOf(':') >= 0) {
            return id;
        }
        if (namespace == null) {
            throw new IllegalStateException(what + ": id '" + id + "' has no namespace and no default namespace is set");
        }
        return namespace + ":" + id;
    }

    List<Method> hooks(Class<?> cls, String desc) {
        List<Method> result = new ArrayList<>();
        for (ScannedMethod scanned : methodsByClass.getOrDefault(cls.getName(), List.of())) {
            if (scanned.isStatic() && scanned.annotationDescs().contains(desc)) {
                result.add(resolveMethod(scanned.className(), scanned.name(), scanned.descriptor()));
            }
        }
        return result;
    }

    private List<Method> allHooks(Class<?> cls, RegistrationAdapter<?> adapter) {
        List<Method> result = new ArrayList<>();
        for (Class<? extends Annotation> annotation : adapter.hookAnnotations()) {
            result.addAll(hooks(cls, org.objectweb.asm.Type.getDescriptor(annotation)));
        }
        return result;
    }

    private ClassLoader loaderFor(String className) {
        ClassLoader loader = loaders.get(className);
        return loader != null ? loader : platform.loader(className);
    }

    private Class<?> load(String className) {
        try {
            return Class.forName(className, false, loaderFor(className));
        } catch (ClassNotFoundException | LinkageError e) {
            throw new IllegalStateException("Can't load the scanned class " + className, e);
        }
    }

    private Class<?> classOf(Type type, ClassLoader loader) throws ClassNotFoundException {
        return switch (type.getSort()) {
            case Type.BOOLEAN -> boolean.class;
            case Type.BYTE -> byte.class;
            case Type.CHAR -> char.class;
            case Type.SHORT -> short.class;
            case Type.INT -> int.class;
            case Type.LONG -> long.class;
            case Type.FLOAT -> float.class;
            case Type.DOUBLE -> double.class;
            case Type.VOID -> void.class;
            case Type.ARRAY -> Class.forName(type.getDescriptor().replace('/', '.'), false, loader);
            default -> Class.forName(type.getClassName(), false, loader);
        };
    }

    private Method resolveMethod(String className, String name, String descriptor) {
        Class<?> owner = load(className);
        try {
            Type[] arguments = Type.getArgumentTypes(descriptor);
            Class<?>[] parameters = new Class<?>[arguments.length];
            for (int i = 0; i < arguments.length; i++) {
                parameters[i] = classOf(arguments[i], owner.getClassLoader());
            }
            return owner.getDeclaredMethod(name, parameters);
        } catch (ReflectiveOperationException | LinkageError e) {
            throw new IllegalStateException("Can't find the method " + className + "#" + name + descriptor, e);
        }
    }

    private Field field(Class<?> owner, String name, String what) {
        try {
            return owner.getDeclaredField(name);
        } catch (ReflectiveOperationException | LinkageError e) {
            throw new IllegalStateException("Can't find the field " + what, e);
        }
    }

    private static String whatOf(ScannedElement element) {
        return element.member() == null ? element.className() : element.className() + "#" + element.member();
    }

    private static String text(Map<String, Object> values, String key) {
        return values.get(key) instanceof String text ? text : "";
    }

    private String namespaceOf(ScannedElement element) {
        ScannedClass scanned = classes.get(element.className());
        if (scanned != null) {
            if (scanned.namespace() != null) {
                return scanned.namespace();
            }
            if (scanned.packageNamespace() != null) {
                return scanned.packageNamespace();
            }
        }
        return element.namespace();
    }

    private void prepare() {
        if (!pending.isEmpty()) {
            ScanResult added = ScanResult.merge(pending.toArray(new ScanResult[0])).without(known);
            List<ScanResult> definitions = lookUpDefinitions(added);
            ScanResult merged = ScanResult.merge(known, added);
            if (!definitions.isEmpty()) {
                ScanResult[] all = new ScanResult[definitions.size() + 1];
                all[0] = merged;
                for (int i = 0; i < definitions.size(); i++) {
                    all[i + 1] = definitions.get(i);
                }
                merged = ScanResult.merge(all);
            }
            List<ScannedElement> elements = added.resolve(merged);
            known = merged;
            pending.clear();
            for (ScannedClass scanned : added.classes()) {
                classes.put(scanned.name(), scanned);
            }
            for (ScannedMethod method : added.methods()) {
                methodsByClass.computeIfAbsent(method.className(), name -> new ArrayList<>()).add(method);
            }
            for (ScannedElement element : elements) {
                if (element.annotationDesc().equals(ScanResult.CREATE_REGISTRY_DESC)) {
                    queued.add(element);
                }
            }
            for (ScannedElement element : elements) {
                if (!element.annotationDesc().equals(ScanResult.CREATE_REGISTRY_DESC)) {
                    queued.add(element);
                }
            }
        }
        while (!queued.isEmpty()) {
            ScannedElement element = queued.get(0);
            Class<?> owner = load(element.className());
            if (element.annotationDesc().equals(ScanResult.CREATE_REGISTRY_DESC)) {
                createRegistry(element, owner);
            } else if (element.annotationDesc().equals(ScanResult.REGISTER_DESC)) {
                buildEntry(element, owner);
            } else if (element.annotationDesc().equals(ScanResult.CALLBACK_DESC)) {
                buildCallback(element, owner);
            }
            queued.remove(0);
        }
    }

    private List<ScanResult> lookUpDefinitions(ScanResult added) {
        List<ScanResult> found = new ArrayList<>();
        Map<String, List<Map<String, Object>>> metas = known.metaAnnotations();
        for (ScannedElement element : added.elements()) {
            String desc = element.annotationDesc();
            if (desc.equals(ScanResult.REGISTER_DESC) || desc.equals(ScanResult.CALLBACK_DESC) || desc.equals(ScanResult.CREATE_REGISTRY_DESC)) {
                continue;
            }
            String name = ScanResult.className(desc);
            if (metas.containsKey(name) || classes.containsKey(name) || !checkedDefinitions.add(name)) {
                continue;
            }
            ClassLoader loader = loaderFor(element.className());
            try (InputStream stream = loader == null ? null : loader.getResourceAsStream(name.replace('.', '/') + ".class")) {
                if (stream == null) {
                    continue;
                }
                ClassScanner scanner = new ClassScanner();
                scanner.scan(stream, element.namespace());
                ScanResult result = scanner.result();
                if (!result.metaAnnotations().isEmpty()) {
                    found.add(result);
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return found;
    }

    private static void requireStatic(int modifiers, String what) {
        if (!Modifier.isStatic(modifiers)) {
            throw new IllegalStateException(what + " has to be static to be registered");
        }
    }

    @SuppressWarnings("unchecked")
    private Ref<Object> readRef(Field field) {
        Object ref = readStatic(field);
        if (ref == null) {
            throw new IllegalStateException(field + " is null, give it Ref.create()");
        }
        return (Ref<Object>) ref;
    }

    private Object readStatic(Field field) {
        try {
            field.setAccessible(true);
            return field.get(null);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Can't read " + field, e);
        }
    }

    private void createRegistry(ScannedElement element, Class<?> owner) {
        String what = whatOf(element);
        Field field = field(owner, element.member(), what);
        requireStatic(field.getModifiers(), what);
        if (field.getType() != Ref.class) {
            throw new IllegalStateException(what + " has to be a Ref to create a registry");
        }
        String id = infer(text(element.values(), "value"), namespaceOf(element), what);
        java.lang.reflect.Type fieldType = field.getGenericType();
        Object registry = platform.createRegistry(id, fieldType);
        if (registry == null) {
            throw new IllegalStateException(what + ": the platform can't create the registry " + id);
        }
        readRef(field).bind(id, registry);
        if (platform == defaultPlatform && registry instanceof SimpleRegistry<?> simple) {
            java.lang.reflect.Type elementType = Types.arg(Types.arg(fieldType, 0), 0);
            if (elementType == null) {
                throw new IllegalStateException(what + " needs the type of what the registry holds, as in Ref<SimpleRegistry<Spell>>");
            }
            bindSimple(id, Types.erasure(elementType), simple);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void bindSimple(String id, Class<?> valueType, SimpleRegistry<?> registry) {
        bindAdapter(SimpleRegistryAdapter.of(id, (Class) valueType, (SimpleRegistry) registry), true);
    }

    private void claimId(String registry, String id, String what) {
        if (!claimedIds.computeIfAbsent(registry, name -> new HashSet<>()).add(id)) {
            throw new IllegalStateException(what + ": duplicate id " + id + " in the registry " + registry);
        }
    }

    private RegistrationAdapter<Object> adapterOrNull(String registry) {
        RegistrationAdapter<Object> adapter = adapters.get(registry);
        if (adapter != null) {
            return adapter;
        }
        RegistrationAdapter<?> supplied = platform.adapterFor(registry);
        if (supplied == null || !supplied.registry().equals(registry)) {
            return null;
        }
        bindAdapter(supplied);
        return adapters.get(registry);
    }

    private RegistrationAdapter<Object> byRegistry(String registry, String what) {
        RegistrationAdapter<Object> adapter = adapterOrNull(registry);
        if (adapter == null) {
            throw new IllegalStateException(what + ": there is no adapter for the registry " + registry);
        }
        return adapter;
    }

    private List<RegistrationAdapter<Object>> claiming(Class<?> cls) {
        List<RegistrationAdapter<Object>> found = new ArrayList<>();
        for (RegistrationAdapter<Object> adapter : adapters.values()) {
            if (adapter.routesByType() && adapter.sourceTypes().contains(cls)) {
                found.add(adapter);
            }
        }
        return found;
    }

    private RegistrationAdapter<Object> only(List<RegistrationAdapter<Object>> found, String what) {
        if (found.size() > 1) {
            List<String> registries = new ArrayList<>();
            for (RegistrationAdapter<Object> adapter : found) {
                registries.add(adapter.registry());
            }
            throw new IllegalStateException(what + " is claimed by several registries: " + String.join(", ", registries));
        }
        return found.get(0);
    }

    private RegistrationAdapter<Object> routeClass(Class<?> owner, String registry, String what) {
        if (!registry.isEmpty()) {
            RegistrationAdapter<Object> adapter = byRegistry(registry, what);
            for (Class<?> source : adapter.sourceTypes()) {
                if (source.isAssignableFrom(owner)) {
                    return adapter;
                }
            }
            throw new IllegalStateException(what + " isn't one of the types the registry " + registry + " takes");
        }
        List<RegistrationAdapter<Object>> found = new ArrayList<>();
        for (Class<?> cls = owner; cls != null && found.isEmpty(); cls = cls.getSuperclass()) {
            found = claiming(cls);
        }
        if (found.isEmpty()) {
            List<Class<?>> level = new ArrayList<>();
            for (Class<?> cls = owner; cls != null; cls = cls.getSuperclass()) {
                level.addAll(List.of(cls.getInterfaces()));
            }
            Set<Class<?>> seen = new HashSet<>();
            while (!level.isEmpty() && found.isEmpty()) {
                List<Class<?>> next = new ArrayList<>();
                for (Class<?> cls : level) {
                    if (!seen.add(cls)) {
                        continue;
                    }
                    for (RegistrationAdapter<Object> adapter : claiming(cls)) {
                        if (!found.contains(adapter)) {
                            found.add(adapter);
                        }
                    }
                    next.addAll(List.of(cls.getInterfaces()));
                }
                level = next;
            }
        }
        if (found.isEmpty()) {
            throw new IllegalStateException(what + " has no registry adapter, no adapter takes " + owner.getName() + " or its supertypes");
        }
        return only(found, what);
    }

    private RegistrationAdapter<Object> routeValue(Class<?> type, String registry, String what) {
        if (!registry.isEmpty()) {
            RegistrationAdapter<Object> adapter = byRegistry(registry, what);
            if (!adapter.valueType().isAssignableFrom(type)) {
                throw new IllegalStateException(what + " is a " + type.getName() + ", which the registry " + registry + " doesn't hold");
            }
            return adapter;
        }
        List<RegistrationAdapter<Object>> fitting = new ArrayList<>();
        for (RegistrationAdapter<Object> adapter : adapters.values()) {
            if (adapter.routesByType() && adapter.valueType().isAssignableFrom(type)) {
                fitting.add(adapter);
            }
        }
        List<RegistrationAdapter<Object>> found = new ArrayList<>();
        for (RegistrationAdapter<Object> adapter : fitting) {
            boolean broader = false;
            for (RegistrationAdapter<Object> other : fitting) {
                if (other.valueType() != adapter.valueType() && adapter.valueType().isAssignableFrom(other.valueType())) {
                    broader = true;
                }
            }
            if (!broader) {
                found.add(adapter);
            }
        }
        if (found.isEmpty()) {
            throw new IllegalStateException(what + " has no registry adapter, no adapter holds " + type.getName());
        }
        return only(found, what);
    }

    private void buildEntry(ScannedElement element, Class<?> owner) {
        Map<String, Object> values = element.values();
        String idText = text(values, "value");
        String registryText = text(values, "registry");
        String what = whatOf(element);
        if (!registryText.isEmpty() && adapterOrNull(registryText) == null) {
            unresolved.add(new Unresolved(element, owner));
            return;
        }
        String namespace = namespaceOf(element);
        Field field = null;
        RegistrationEntry entry;
        RegistrationAdapter<Object> adapter;
        switch (element.kind()) {
            case CLASS -> {
                entry = new RegistrationEntry(this, RegistrationEntry.Kind.CLASS, owner, owner, null);
                adapter = routeClass(owner, registryText, what);
            }
            case FIELD -> {
                field = field(owner, element.member(), what);
                requireStatic(field.getModifiers(), what);
                if (field.getType() == Ref.class) {
                    java.lang.reflect.Type target = Types.arg(field.getGenericType(), 0);
                    if (target == null) {
                        throw new IllegalStateException(what + " needs the type of its value, as in Ref<Spell>");
                    }
                    entry = new RegistrationEntry(this, RegistrationEntry.Kind.REF_FIELD, owner, Types.erasure(target), field);
                    entry.targetType = target;
                    adapter = routeValue(entry.sourceClass(), registryText, what);
                    entry.ref = readRef(field);
                } else {
                    entry = new RegistrationEntry(this, RegistrationEntry.Kind.FIELD, owner, field.getType(), field);
                    entry.targetType = field.getGenericType();
                    entry.produced = field.getGenericType();
                    adapter = routeValue(field.getType(), registryText, what);
                }
            }
            default -> {
                Method method = resolveMethod(element.className(), element.member(), element.descriptor());
                requireStatic(method.getModifiers(), what);
                entry = new RegistrationEntry(this, RegistrationEntry.Kind.METHOD, owner, method.getReturnType(), method);
                entry.targetType = method.getGenericReturnType();
                entry.produced = method.getGenericReturnType();
                adapter = routeValue(method.getReturnType(), registryText, what);
            }
        }
        entry.adapter = adapter;
        entry.registry = adapter.registry();
        entry.variant = text(values, "variant");
        String id;
        if (!idText.isEmpty()) {
            id = infer(idText, namespace, what);
        } else if (entry.source() == RegistrationEntry.Kind.FIELD) {
            Object value = readStatic(field);
            String own = value == null ? null : adapter.idOf(entry, value);
            if (own == null) {
                throw new IllegalStateException(what + " has no id, give it one or make its value carry one");
            }
            entry.preloaded = true;
            entry.value = value;
            id = infer(own, namespace, what);
        } else if (entry.source() == RegistrationEntry.Kind.CLASS && adapter.idOfClass(owner) != null) {
            id = infer(adapter.idOfClass(owner), namespace, what);
        } else {
            throw new IllegalStateException(what + " has an empty id, only fields whose adapter supplies an id can leave it out");
        }
        entry.assignId(id);
        if (entry.source() == RegistrationEntry.Kind.CLASS || entry.source() == RegistrationEntry.Kind.REF_FIELD) {
            entry.produced = adapter.producedType(entry);
        }
        if (values.get("after") instanceof List<?> afterIds) {
            for (Object after : afterIds) {
                entry.after.add(infer((String) after, namespace, what));
            }
        }
        claimId(entry.registry, id, what);
        if (entry.member != null) {
            claimedMembers.add(entry.member);
        }
        entries.add(entry);
    }

    private void buildCallback(ScannedElement element, Class<?> owner) {
        String what = whatOf(element);
        Method method = resolveMethod(element.className(), element.member(), element.descriptor());
        requireStatic(method.getModifiers(), what);
        for (Parameter parameter : method.getParameters()) {
            Class<?> type = parameter.getType();
            if (type != Ref.class && type != Supplier.class && type != RegistrationContext.class && type != String.class) {
                throw new IllegalStateException(what + " can only take Ref, Supplier, RegistrationContext or String parameters, not " + type.getName());
            }
        }
        RegistrationEntry entry = new RegistrationEntry(this, RegistrationEntry.Kind.CALLBACK, owner, owner, method);
        entry.namespace = namespaceOf(element);
        claimedMembers.add(method);
        entries.add(entry);
    }

    private void invokeCallback(RegistrationEntry entry) {
        Method method = (Method) entry.member;
        RegistrationContext context = new CallbackContext(entry);
        Parameter[] parameters = method.getParameters();
        Object[] arguments = new Object[parameters.length];
        for (int i = 0; i < parameters.length; i++) {
            Class<?> type = parameters[i].getType();
            if (type == String.class) {
                arguments[i] = entry.namespace();
            } else if (type == RegistrationContext.class) {
                arguments[i] = context;
            } else {
                arguments[i] = injection.value(entry, parameters[i]);
            }
        }
        Injection.invoke(method, arguments);
    }

    private final class CallbackContext implements RegistrationContext {

        private final RegistrationEntry callback;

        CallbackContext(RegistrationEntry callback) {
            this.callback = callback;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> Ref<T> register(String registryId, String id, Supplier<?> value) {
            String what = callback.describe();
            RegistrationAdapter<Object> adapter = byRegistry(registryId, what);
            RegistrationEntry entry = new RegistrationEntry(RegistrySystem.this, RegistrationEntry.Kind.CALLBACK, callback.owner(), Object.class, null);
            entry.adapter = adapter;
            entry.registry = registryId;
            entry.assignId(infer(id, callback.namespace(), what));
            claimId(registryId, entry.id(), what);
            dynamicEntries.add(entry);
            entry.submitted = true;
            submit(entry, () -> {
                if (!entry.created) {
                    entry.value = value.get();
                    entry.created = true;
                    entry.ref.bind(entry.id, entry.value);
                }
                return entry.value;
            });
            return (Ref<T>) entry.ref;
        }
    }

    private void submit(RegistrationEntry entry, Supplier<Object> supplier) {
        if (currentWhich == null || currentWhich.test(entry.adapter)) {
            entry.adapter.register(entry, supplier);
            return;
        }
        deferred.computeIfAbsent(entry.adapter, adapter -> new ArrayList<>()).add(() -> entry.adapter.register(entry, supplier));
    }

    private void flushDeferred(Predicate<RegistrationAdapter<?>> which) {
        for (RegistrationAdapter<?> adapter : new ArrayList<>(deferred.keySet())) {
            if (which.test(adapter)) {
                for (Runnable runnable : deferred.remove(adapter)) {
                    runnable.run();
                }
            }
        }
    }

    private Supplier<Object> supplierOf(RegistrationEntry entry) {
        return () -> {
            if (!entry.created) {
                Object created = produce(entry);
                if (created == null) {
                    throw new IllegalStateException(entry.describe() + " produced null");
                }
                entry.value = created;
                entry.created = true;
                entry.ref.bind(entry.id, created);
                bindClassRefs(entry);
            }
            return entry.value;
        };
    }

    private Object produce(RegistrationEntry entry) {
        switch (entry.source()) {
            case METHOD -> {
                Method method = (Method) entry.member;
                return Injection.invoke(method, injection.arguments(entry, method, new Object[0], false, null));
            }
            case FIELD -> {
                return entry.preloaded ? entry.value : readStatic((Field) entry.member);
            }
            case REF_FIELD -> {
                Supplier<?> factory = entry.ref.factory();
                return factory == null ? entry.adapter.create(entry) : factory.get();
            }
            default -> {
                return entry.adapter.create(entry);
            }
        }
    }

    private static String variantFieldName(String variant) {
        return variant.toUpperCase().replaceAll("[^A-Za-z0-9]", "_");
    }

    private void bindClassRefs(RegistrationEntry entry) {
        if (entry.source() != RegistrationEntry.Kind.CLASS) {
            return;
        }
        Class<?> cls = entry.sourceClass();
        Field[] fields;
        try {
            fields = cls.getDeclaredFields();
        } catch (LinkageError | TypeNotPresentException e) {
            throw new IllegalStateException("Can't fill the Ref fields of " + cls.getName(), e);
        }
        int variants = 0;
        for (RegistrationEntry other : entries) {
            if (other.source() == RegistrationEntry.Kind.CLASS && other.sourceClass() == cls) {
                variants++;
            }
        }
        for (Field field : fields) {
            if (!Modifier.isStatic(field.getModifiers()) || field.getType() != Ref.class || claimedMembers.contains(field)) {
                continue;
            }
            java.lang.reflect.Type wanted = Types.arg(field.getGenericType(), 0);
            if (wanted == null || !Types.matches(entry.produced, wanted)) {
                continue;
            }
            if (variants > 1 && !field.getName().equals(variantFieldName(entry.variant))) {
                continue;
            }
            @SuppressWarnings("unchecked")
            Ref<Object> ref = (Ref<Object>) readStatic(field);
            if (ref != null) {
                ref.bind(entry.id, entry.value);
            }
        }
    }

    private boolean usesDefaultCreate(RegistrationAdapter<?> adapter) {
        try {
            return adapter.getClass().getMethod("create", RegistrationEntry.class).getDeclaringClass() == RegistrationAdapter.class;
        } catch (NoSuchMethodException e) {
            return true;
        }
    }

    private Set<RegistrationEntry> needs(RegistrationEntry entry) {
        Set<RegistrationEntry> needs = new LinkedHashSet<>();
        if (entry.source() == RegistrationEntry.Kind.METHOD) {
            injection.collectEdges(entry, (Method) entry.member, needs, false);
        } else if ((entry.source() == RegistrationEntry.Kind.CLASS || entry.source() == RegistrationEntry.Kind.REF_FIELD) && usesDefaultCreate(entry.adapter) && entry.ref.factory() == null) {
            injection.collectEdges(entry, injection.pick(entry, entry.sourceClass(), new Object[0]), needs, false);
        }
        if (entry.source() == RegistrationEntry.Kind.CALLBACK) {
            return needs;
        }
        List<Class<?>> hookClasses = entry.owner() == entry.sourceClass() ? List.of(entry.owner()) : List.of(entry.owner(), entry.sourceClass());
        for (Class<?> cls : hookClasses) {
            for (Method hook : allHooks(cls, entry.adapter)) {
                injection.collectEdges(entry, hook, needs, true);
            }
        }
        for (String id : entry.after) {
            addNeeds(entry, needs, entry.registry, id, true);
        }
        for (String id : entry.adapter.dependsOn(entry)) {
            addNeeds(entry, needs, entry.adapter.dependencyRegistry(), infer(id, entry.namespace(), entry.describe()), false);
        }
        return needs;
    }

    /**
     * Adds the entries with the id in the registry. A required id that isn't in the registry falls back to the entries
     * with that id in any registry, and throws if there are none.
     */
    private void addNeeds(RegistrationEntry entry, Set<RegistrationEntry> needs, String registry, String id, boolean required) {
        if (addMatching(entry, needs, registry, id) || !required) {
            return;
        }
        if (!addMatching(entry, needs, null, id)) {
            throw new IllegalStateException(entry.describe() + " is meant to register after " + id + ", but no entry has that id");
        }
    }

    private boolean addMatching(RegistrationEntry entry, Set<RegistrationEntry> needs, String registry, String id) {
        boolean found = false;
        for (RegistrationEntry other : entries) {
            if (other != entry && other.source() != RegistrationEntry.Kind.CALLBACK && id.equals(other.id()) && (registry == null || registry.equals(other.registry))) {
                needs.add(other);
                found = true;
            }
        }
        return found;
    }

    private List<RegistrationEntry> sort(List<RegistrationEntry> batch) {
        int size = batch.size();
        Map<RegistrationEntry, Integer> indices = new IdentityHashMap<>();
        for (int i = 0; i < size; i++) {
            indices.put(batch.get(i), i);
        }
        List<Set<Integer>> needsOf = new ArrayList<>();
        List<List<Integer>> dependents = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            needsOf.add(new LinkedHashSet<>());
            dependents.add(new ArrayList<>());
        }
        int[] waiting = new int[size];
        for (int i = 0; i < size; i++) {
            RegistrationEntry entry = batch.get(i);
            for (RegistrationEntry need : needs(entry)) {
                checkRanks(entry, need);
                if (need.submitted) {
                    continue;
                }
                Integer j = indices.get(need);
                if (j == null) {
                    throw new IllegalStateException(entry.describe() + " needs " + need.describe() + ", which is registered in a later run. Take it as Ref<T> or Supplier<T>");
                }
                if (needsOf.get(i).add(j)) {
                    dependents.get(j).add(i);
                    waiting[i]++;
                }
            }
        }
        int[] orders = new int[size];
        for (int i = 0; i < size; i++) {
            String registry = batch.get(i).registry;
            orders[i] = registry == null ? Integer.MAX_VALUE : platform.order(registry);
        }
        PriorityQueue<Integer> ready = new PriorityQueue<>(Comparator.<Integer>comparingInt(i -> orders[i]).thenComparingInt(i -> i));
        for (int i = 0; i < size; i++) {
            if (waiting[i] == 0) {
                ready.add(i);
            }
        }
        List<RegistrationEntry> order = new ArrayList<>();
        while (!ready.isEmpty()) {
            int next = ready.poll();
            order.add(batch.get(next));
            for (int dependent : dependents.get(next)) {
                if (--waiting[dependent] == 0) {
                    ready.add(dependent);
                }
            }
        }
        if (order.size() < size) {
            throw cycle(batch, needsOf, waiting);
        }
        return order;
    }

    private void checkRanks(RegistrationEntry entry, RegistrationEntry need) {
        if (entry.registry == null || need.registry == null) {
            return;
        }
        int entryRank = platform.rank(entry.registry);
        int needRank = platform.rank(need.registry);
        if (entryRank >= 0 && needRank >= 0 && needRank > entryRank) {
            throw new IllegalStateException(entry.describe() + " (" + entry.registry + ") needs " + need.describe() + " (" + need.registry + "), which is registered after it. Take it as Ref<T> or Supplier<T>");
        }
        if (entryRank < 0 && needRank >= 0) {
            throw new IllegalStateException(entry.describe() + " (" + entry.registry + ") registers right away but needs " + need.describe() + " (" + need.registry + "), which only exists once the loader fires its registry. Take it as Ref<T> or Supplier<T>");
        }
    }

    private IllegalStateException cycle(List<RegistrationEntry> batch, List<Set<Integer>> needsOf, int[] waiting) {
        int[] state = new int[batch.size()];
        for (int start = 0; start < batch.size(); start++) {
            if (waiting[start] > 0 && state[start] == 0) {
                List<Integer> path = new ArrayList<>();
                List<Integer> found = visit(start, needsOf, waiting, state, path);
                if (found != null) {
                    StringBuilder names = new StringBuilder();
                    for (int index : found) {
                        if (!names.isEmpty()) {
                            names.append(" -> ");
                        }
                        names.append(batch.get(index).describe());
                    }
                    return new IllegalStateException("Registration cycle: " + names + ". Take one of these as Ref<T> or Supplier<T> to break it");
                }
            }
        }
        return new IllegalStateException("Registration cycle. Take one of the entries as Ref<T> or Supplier<T> to break it");
    }

    private List<Integer> visit(int node, List<Set<Integer>> needsOf, int[] waiting, int[] state, List<Integer> path) {
        state[node] = 1;
        path.add(node);
        for (int need : needsOf.get(node)) {
            if (waiting[need] <= 0) {
                continue;
            }
            if (state[need] == 1) {
                List<Integer> found = new ArrayList<>(path.subList(path.indexOf(need), path.size()));
                found.add(need);
                return found;
            }
            if (state[need] == 0) {
                List<Integer> found = visit(need, needsOf, waiting, state, path);
                if (found != null) {
                    return found;
                }
            }
        }
        path.remove(path.size() - 1);
        state[node] = 2;
        return null;
    }

    private record Unresolved(ScannedElement element, Class<?> owner) {
    }

    private final class DefaultPlatform implements RegistrationPlatform {

        @Override
        public int rank(String registry) {
            return -1;
        }

        @Override
        public ClassLoader loader(String className) {
            return RegistrySystem.class.getClassLoader();
        }

        @Override
        public Object createRegistry(String id, java.lang.reflect.Type fieldRefType) {
            java.lang.reflect.Type inner = Types.arg(fieldRefType, 0);
            if (inner != null && Types.erasure(inner) == SimpleRegistry.class) {
                return new SimpleRegistry<>();
            }
            return null;
        }
    }
}
