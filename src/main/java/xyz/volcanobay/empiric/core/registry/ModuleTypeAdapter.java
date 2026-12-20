package xyz.volcanobay.empiric.core.registry;

import xyz.volcanobay.empiric.core.attachment.Attachment;
import xyz.volcanobay.empiric.core.data.layout.Accessors;
import xyz.volcanobay.empiric.core.module.Module;
import xyz.volcanobay.empiric.core.module.ModuleProperties;
import xyz.volcanobay.empiric.core.module.ModuleSystem;
import xyz.volcanobay.empiric.core.module.ModuleType;

import java.lang.annotation.Annotation;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.*;
import java.util.*;
import java.util.function.Supplier;

/**
 * Registers {@link ModuleType} fields and methods into a {@link ModuleSystem}. A type without an id gets the id of
 * its entry.
 * <p>
 * It also registers module classes that have {@code @Register}. The kind of the module type comes from the attachment
 * type in the class's {@code Module<A>} supertype and from the kinds bound with {@link #kind}. A class like that needs
 * a no-arg constructor, and can have one {@link ModuleProperties} method to set up its builder. Static {@link Ref}
 * fields in the class that hold the module type are filled in.
 */
@SuppressWarnings({"rawtypes", "unchecked"})
public final class ModuleTypeAdapter implements RegistrationAdapter<ModuleType> {

    public static final String REGISTRY = "empiric-core:module";

    /**
     * Makes the builder of one kind of module type.
     */
    public interface KindFactory<A extends Attachment> {

        <M extends Module<A>> ModuleType.Builder<M, A, ?> create(Class<M> moduleClass, Supplier<M> factory);
    }

    private record Kind(Class<?> typeClass, KindFactory factory) {
    }

    private record Parameterized(Class<?> raw, Type[] arguments) implements ParameterizedType {

        @Override
        public Type[] getActualTypeArguments() {
            return arguments.clone();
        }

        @Override
        public Type getRawType() {
            return raw;
        }

        @Override
        public Type getOwnerType() {
            return null;
        }
    }

    private final ModuleSystem modules;
    private final Map<Class<?>, Kind> kinds = new LinkedHashMap<>();
    private final Set<Class<?>> classes = new HashSet<>();

    public ModuleTypeAdapter(ModuleSystem modules) {
        this.modules = modules;
    }

    /**
     * Binds the kind of module type for modules that attach to the attachment class or to its subclasses, so module
     * classes with {@code @Register} can get a module type of it. The most specific kind wins when a module's
     * attachment type fits several.
     *
     * @param typeClass the class of the module type the factory builds, like {@code HolderModuleType.class}. Its first
     *                  type parameter has to be the module class and its second the attachment class.
     * @param factory   makes the builder, usually a reference to a {@code builder} method
     * @throws IllegalStateException if the attachment class already has a kind
     */
    public synchronized <A extends Attachment> void kind(Class<A> attachmentClass, Class<? extends ModuleType> typeClass, KindFactory<A> factory) {
        if (kinds.putIfAbsent(attachmentClass, new Kind(typeClass, factory)) != null) {
            throw new IllegalStateException(attachmentClass.getName() + " already has a module kind");
        }
    }

    @Override
    public String registry() {
        return REGISTRY;
    }

    @Override
    public Class<ModuleType> valueType() {
        return ModuleType.class;
    }

    @Override
    public List<Class<?>> sourceTypes() {
        return List.of(Module.class);
    }

    @Override
    public String idOf(ModuleType value) {
        return value.id();
    }

    @Override
    public Type producedType(RegistrationEntry entry) {
        if (entry.source() != RegistrationEntry.Kind.CLASS) {
            return RegistrationAdapter.super.producedType(entry);
        }
        Class<?> moduleClass = entry.sourceClass();
        synchronized (this) {
            if (!classes.add(moduleClass)) {
                throw new IllegalStateException(moduleClass.getName() + " has several @Register annotations, a module class maps to one module type");
            }
        }
        Class<?> typeClass = kindOf(moduleClass).typeClass();
        TypeVariable<?>[] parameters = typeClass.getTypeParameters();
        Type[] arguments = new Type[parameters.length];
        for (int i = 0; i < arguments.length; i++) {
            arguments[i] = i == 0 ? moduleClass : i == 1 ? attachmentOf(moduleClass) : parameters[i];
        }
        return new Parameterized(typeClass, arguments);
    }

    @Override
    public List<Class<? extends Annotation>> hookAnnotations() {
        return List.of(ModuleProperties.class);
    }

    @Override
    public ModuleType create(RegistrationEntry entry) {
        if (entry.source() != RegistrationEntry.Kind.CLASS) {
            throw new IllegalStateException(entry.describe() + " is a ref to a module type, only module classes and module type values can be registered");
        }
        Class<?> moduleClass = entry.sourceClass();
        ModuleType.Builder builder = kindOf(moduleClass).factory().create(moduleClass, constructorOf(moduleClass));
        entry.hook(ModuleProperties.class, void.class, builder);
        ModuleType type = builder.build();
        type.assignId(entry.id());
        return type;
    }

    @Override
    public void register(RegistrationEntry entry, Supplier<ModuleType> value) {
        ModuleType<?, ?> type = value.get();
        if (type.id() == null) {
            type.assignId(entry.id());
        } else if (!type.id().equals(entry.id())) {
            throw new IllegalStateException(entry.describe() + " is registered as " + entry.id() + ", but the module type has the id " + type.id());
        }
        modules.register(type);
    }

    private synchronized Kind kindOf(Class<?> moduleClass) {
        Class<?> attachment = attachmentOf(moduleClass);
        List<Class<?>> level = List.of(attachment);
        Set<Class<?>> seen = new HashSet<>();
        while (!level.isEmpty()) {
            for (Class<?> cls : level) {
                Kind kind = kinds.get(cls);
                if (kind != null) {
                    return kind;
                }
            }
            List<Class<?>> next = new ArrayList<>();
            for (Class<?> cls : level) {
                if (cls.getSuperclass() != null && seen.add(cls.getSuperclass())) {
                    next.add(cls.getSuperclass());
                }
                for (Class<?> parent : cls.getInterfaces()) {
                    if (seen.add(parent)) {
                        next.add(parent);
                    }
                }
            }
            level = next;
        }
        throw new IllegalStateException(moduleClass.getName() + " attaches to " + attachment.getName() + ", which has no module kind; register a ModuleType field instead");
    }

    private static Class<?> attachmentOf(Class<?> moduleClass) {
        Map<TypeVariable<?>, Type> bindings = new HashMap<>();
        for (Class<?> cls = moduleClass; cls != null && cls != Object.class; cls = cls.getSuperclass()) {
            if (!(cls.getGenericSuperclass() instanceof ParameterizedType parameterized)) {
                continue;
            }
            Class<?> raw = (Class<?>) parameterized.getRawType();
            TypeVariable<?>[] variables = raw.getTypeParameters();
            Type[] arguments = parameterized.getActualTypeArguments();
            for (int i = 0; i < variables.length; i++) {
                Type argument = arguments[i];
                if (argument instanceof TypeVariable<?> variable && bindings.containsKey(variable)) {
                    argument = bindings.get(variable);
                }
                bindings.put(variables[i], argument);
            }
            if (raw == Module.class) {
                Type attachment = bindings.get(variables[0]);
                return attachment == null ? Attachment.class : Types.erasure(attachment);
            }
        }
        return Attachment.class;
    }

    private static Supplier<Module<?>> constructorOf(Class<?> moduleClass) {
        if (Modifier.isAbstract(moduleClass.getModifiers())) {
            throw new IllegalStateException(moduleClass.getName() + " is abstract, so it can't be registered as a module");
        }
        try {
            Constructor<?> constructor = moduleClass.getDeclaredConstructor();
            constructor.setAccessible(true);
            MethodHandle handle = MethodHandles.lookup().unreflectConstructor(constructor);
            return Accessors.bind(Supplier.class, handle);
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException(moduleClass.getName() + " needs a constructor with no parameters to be registered as a module", e);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Can't access the constructor of " + moduleClass.getName(), e);
        }
    }
}
