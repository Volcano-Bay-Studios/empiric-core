package xyz.volcanobay.empiric.core.system;

import xyz.volcanobay.empiric.core.attachment.Attachment;
import xyz.volcanobay.empiric.core.attachment.AttachmentType;
import xyz.volcanobay.empiric.core.data.layout.Accessors;
import xyz.volcanobay.empiric.core.module.Module;
import xyz.volcanobay.empiric.core.module.ModuleSystem;
import xyz.volcanobay.empiric.core.module.ModuleType;
import xyz.volcanobay.empiric.core.module.Side;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.util.*;

final class UnitTemplate {

    enum Kind {
        MODULE,
        ATTACHMENT,
        RESOURCE,
        DELTA_FLOAT,
        DELTA_DOUBLE,
        BUFFER
    }

    final String id;
    final Kind[] kinds;
    final int[] positions;
    final Class<?>[] resourceTypes;
    final List<ModuleType<?, ?>> required = new ArrayList<>();
    final List<ModuleType<?, ?>> without = new ArrayList<>();
    final BitSet reads = new BitSet();
    final BitSet writes = new BitSet();
    final Set<Class<?>> resourceReads = new LinkedHashSet<>();
    final Set<Class<?>> resourceWrites = new LinkedHashSet<>();
    final List<String> pinReasons = new ArrayList<>();
    boolean needsBuffer;
    Invoker invoker;

    void addLinkedTypes(ModuleSystem modules) {
        addLinked(modules, (BitSet) reads.clone(), reads);
        addLinked(modules, (BitSet) writes.clone(), writes);
    }

    private void addLinked(ModuleSystem modules, BitSet direct, BitSet target) {
        List<ModuleType<?, ?>> types = modules.types();
        for (int i = direct.nextSetBit(0); i >= 0; i = direct.nextSetBit(i + 1)) {
            for (ModuleType<?, ?> linked : modules.linkedTypes(types.get(i))) {
                target.set(linked.index());
            }
        }
    }

    private UnitTemplate(String id, int parameters) {
        this.id = id;
        this.kinds = new Kind[parameters];
        this.positions = new int[parameters];
        this.resourceTypes = new Class<?>[parameters];
    }

    static UnitTemplate parse(SystemScheduler scheduler, Object system, Method method, String systemId, boolean mutate) {
        return parse(scheduler, system, method, systemId, mutate, -1, null);
    }

    /**
     * @param boundIndex The parameter whose interface type stands for {@code bound}, or -1
     * @param bound      The module type that parameter takes in this unit
     */
    @SuppressWarnings("unchecked")
    static UnitTemplate parse(SystemScheduler scheduler, Object system, Method method, String systemId, boolean mutate, int boundIndex, ModuleType<?, ?> bound) {
        ModuleSystem modules = scheduler.engine().modules();
        Resources resources = scheduler.resources();
        String id = systemId + "#" + method.getName() + (bound == null ? "" : "[" + bound.id() + "]");
        Parameter[] parameters = method.getParameters();
        UnitTemplate template = new UnitTemplate(id, parameters.length);
        AttachmentType<?, ?> attachmentType = null;
        boolean hasAttachment = false;
        for (int i = 0; i < parameters.length; i++) {
            Parameter parameter = parameters[i];
            Class<?> type = parameter.getType();
            String where = id + " parameter " + i + " (" + type.getSimpleName() + ")";
            if (parameter.isAnnotationPresent(Read.class) && !Module.class.isAssignableFrom(type) && i != boundIndex) {
                throw new IllegalStateException(where + " has @Read but isn't a module");
            }
            if (parameter.isAnnotationPresent(DeltaTime.class)) {
                if (mutate) {
                    throw new IllegalStateException(where + " can't take the delta time in an @OnMutate method");
                }
                if (type == float.class) {
                    template.kinds[i] = Kind.DELTA_FLOAT;
                } else if (type == double.class) {
                    template.kinds[i] = Kind.DELTA_DOUBLE;
                } else {
                    throw new IllegalStateException(where + " has @DeltaTime, so it has to be a float or a double");
                }
            } else if (parameter.isAnnotationPresent(Resource.class)) {
                template.kinds[i] = Kind.RESOURCE;
                template.resourceTypes[i] = type;
                if (resources.isThreadSafe(type)) {
                    template.resourceReads.add(type);
                } else {
                    template.resourceWrites.add(type);
                }
            } else if (type == CommandBuffer.class) {
                if (mutate) {
                    throw new IllegalStateException(where + " can't take a CommandBuffer in an @OnMutate method");
                }
                template.kinds[i] = Kind.BUFFER;
                template.needsBuffer = true;
            } else if (i == boundIndex || Module.class.isAssignableFrom(type)) {
                ModuleType<?, ?> moduleType;
                if (i == boundIndex) {
                    moduleType = bound;
                } else {
                    try {
                        moduleType = modules.typeOf((Class<? extends Module<?>>) type);
                    } catch (IllegalStateException e) {
                        throw new IllegalStateException(where + ": " + e.getMessage(), e);
                    }
                }
                if (template.required.contains(moduleType)) {
                    throw new IllegalStateException(where + " takes " + moduleType.id() + " a second time");
                }
                if (attachmentType != null && attachmentType != moduleType.attachmentType()) {
                    throw new IllegalStateException(where + " is on " + moduleType.attachmentType().id() + " but the other modules are on " + attachmentType.id());
                }
                attachmentType = moduleType.attachmentType();
                template.kinds[i] = Kind.MODULE;
                template.positions[i] = template.required.size();
                template.required.add(moduleType);
                if (parameter.isAnnotationPresent(Read.class)) {
                    template.reads.set(moduleType.index());
                } else {
                    template.writes.set(moduleType.index());
                }
            } else if (Attachment.class.isAssignableFrom(type)) {
                template.kinds[i] = Kind.ATTACHMENT;
                hasAttachment = true;
            } else {
                throw new IllegalStateException(where + " isn't a module, an attachment, a @Resource, a @DeltaTime or a CommandBuffer");
            }
        }
        if (hasAttachment && template.required.isEmpty()) {
            throw new IllegalStateException(id + " takes an attachment but no module, so there is no attachment to give it");
        }
        if (mutate && template.required.size() != 1) {
            throw new IllegalStateException(id + " has to take exactly one module in an @OnMutate method");
        }
        Without exclusion = method.getAnnotation(Without.class);
        if (exclusion != null) {
            for (Class<? extends Module<?>> excluded : exclusion.value()) {
                ModuleType<?, ?> excludedType;
                try {
                    excludedType = modules.typeOf(excluded);
                } catch (IllegalStateException e) {
                    throw new IllegalStateException(id + " @Without: " + e.getMessage(), e);
                }
                if (attachmentType != null && attachmentType != excludedType.attachmentType()) {
                    throw new IllegalStateException(id + " excludes " + excludedType.id() + ", which is on another attachment type");
                }
                if (template.required.contains(excludedType)) {
                    throw new IllegalStateException(id + " both requires and excludes " + excludedType.id());
                }
                template.without.add(excludedType);
            }
        }
        if (!mutate) {
            template.pin(scheduler, system, method, parameters);
        }
        template.invoker = bind(system, method, parameters.length);
        return template;
    }

    private void pin(SystemScheduler scheduler, Object system, Method method, Parameter[] parameters) {
        boolean parallelSafe = method.isAnnotationPresent(ParallelSafe.class) || system.getClass().isAnnotationPresent(ParallelSafe.class);
        if (!parallelSafe) {
            for (Parameter parameter : parameters) {
                for (Class<?> pinned : scheduler.pinTypes()) {
                    if (pinned.isAssignableFrom(parameter.getType())) {
                        String reason = "parameter " + parameter.getType().getSimpleName() + " is main thread only";
                        if (!pinReasons.contains(reason)) {
                            pinReasons.add(reason);
                        }
                    }
                }
            }
            for (Class<?> resource : resourceWrites) {
                pinReasons.add("resource " + resource.getSimpleName() + " isn't thread safe");
            }
        }
        if (method.isAnnotationPresent(MainThread.class) || system.getClass().isAnnotationPresent(MainThread.class)) {
            pinReasons.add("@MainThread");
        }
    }

    private static Invoker bind(Object system, Method method, int parameters) {
        try {
            MethodHandles.Lookup lookup;
            try {
                lookup = MethodHandles.privateLookupIn(method.getDeclaringClass(), MethodHandles.lookup());
            } catch (IllegalAccessException e) {
                method.setAccessible(true);
                lookup = MethodHandles.lookup();
            }
            MethodHandle handle = lookup.unreflect(method);
            if (!Modifier.isStatic(method.getModifiers())) {
                handle = handle.bindTo(system);
            }
            return Accessors.bind(Invoker.class, handle.asSpreader(Object[].class, parameters));
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Can't call " + method, e);
        }
    }

    Object[] prepare(Resources resources, Side side, double deltaTime) {
        Object[] constants = new Object[kinds.length];
        for (int i = 0; i < kinds.length; i++) {
            switch (kinds[i]) {
                case RESOURCE -> {
                    Object value = resources.get(side, resourceTypes[i]);
                    if (value == null) {
                        throw new IllegalStateException(id + " needs the resource " + resourceTypes[i].getName() + " on " + side + ", put it in systems().resources()");
                    }
                    constants[i] = value;
                }
                case DELTA_FLOAT -> constants[i] = (float) deltaTime;
                case DELTA_DOUBLE -> constants[i] = deltaTime;
                default -> {
                }
            }
        }
        return constants;
    }

    void invokeFor(Module<?> module, Resources resources) {
        Object[] args = prepare(resources, module.side(), 0);
        for (int i = 0; i < kinds.length; i++) {
            if (kinds[i] == Kind.MODULE) {
                args[i] = module;
            } else if (kinds[i] == Kind.ATTACHMENT) {
                args[i] = module.attachment();
            }
        }
        invoker.invoke(args);
    }
}
