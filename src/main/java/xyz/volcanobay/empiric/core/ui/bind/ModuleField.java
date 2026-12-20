package xyz.volcanobay.empiric.core.ui.bind;

import xyz.volcanobay.empiric.core.data.layout.Accessors;
import xyz.volcanobay.empiric.core.data.layout.FieldLayout;
import xyz.volcanobay.empiric.core.data.spec.ObjectSpec;
import xyz.volcanobay.empiric.core.module.Module;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Generated access to one synced {@code @Data} field of a module type by its id, made once per type and field. It reads
 * and writes the field without raising any change event. Writing a field that can be set marks nothing dirty, so callers
 * mark it themselves.
 */
public final class ModuleField {

    private static final Map<ObjectSpec<?>, Map<String, ModuleField>> CACHE = new ConcurrentHashMap<>();

    private final String id;
    private final Class<?> type;
    private final Accessors.ObjectGetter getter;
    private final Accessors.ObjectSetter setter;
    private final boolean clientMutable;

    private ModuleField(FieldLayout layout) {
        this.id = layout.id();
        this.type = layout.type();
        this.getter = Accessors.bind(Accessors.ObjectGetter.class, layout.getter());
        this.setter = layout.setter() == null ? null : Accessors.bind(Accessors.ObjectSetter.class, layout.setter());
        this.clientMutable = layout.data().clientMutable();
    }

    /**
     * The synced field {@code id} of the module's data, which is a {@code @SelfSpec} block entity for self modules.
     */
    public static ModuleField find(Module<?> module, String id) {
        return find(module.spec(), id);
    }

    /**
     * The synced field {@code id} of a module type's spec, or null.
     */
    public static ModuleField find(ObjectSpec<?> spec, String id) {
        return CACHE.computeIfAbsent(spec, ModuleField::index).get(id);
    }

    public Class<?> type() {
        return type;
    }

    /**
     * Whether the field has a setter, so {@link #write} works.
     */
    public boolean settable() {
        return setter != null;
    }

    public Object read(Module<?> module) {
        return getter.get(module.data());
    }

    public void write(Module<?> module, Object value) {
        setter.set(module.data(), value);
    }

    private static Map<String, ModuleField> index(ObjectSpec<?> spec) {
        Map<String, ModuleField> fields = new HashMap<>();
        for (FieldLayout layout : spec.layout().fields()) {
            if (layout.sync()) {
                fields.put(layout.id(), new ModuleField(layout));
            }
        }
        return fields;
    }

    @SuppressWarnings("unchecked")
    <T> Property<T> property(Module<?> module, Class<T> wanted, String user) {
        Class<?> boxed = box(type);
        if (wanted == Object.class || wanted.isAssignableFrom(boxed)) {
            return (Property<T>) new FieldProperty(module, this, Function.identity(), Function.identity());
        }
        if (Number.class.isAssignableFrom(wanted) && Number.class.isAssignableFrom(boxed)) {
            return (Property<T>) new FieldProperty(module, this, value -> number((Number) value, wanted), value -> number((Number) value, boxed));
        }
        if (wanted == String.class) {
            return (Property<T>) new FieldProperty(module, this, String::valueOf, null);
        }
        throw new UiException(user + " wants a " + wanted.getSimpleName() + " but \"" + id + "\" on " + module.type().id() + " is a " + type.getSimpleName());
    }

    /**
     * Turns the number into the boxed or primitive number type, rounding for the whole number types.
     */
    public static Object number(Number value, Class<?> wanted) {
        Class<?> type = box(wanted);
        if (type == Double.class) {
            return value.doubleValue();
        }
        if (type == Float.class) {
            return value.floatValue();
        }
        if (type == Integer.class) {
            return (int) Math.round(value.doubleValue());
        }
        if (type == Long.class) {
            return Math.round(value.doubleValue());
        }
        if (type == Short.class) {
            return (short) Math.round(value.doubleValue());
        }
        if (type == Byte.class) {
            return (byte) Math.round(value.doubleValue());
        }
        return value;
    }

    private static Class<?> box(Class<?> type) {
        if (!type.isPrimitive()) {
            return type;
        }
        if (type == int.class) {
            return Integer.class;
        }
        if (type == long.class) {
            return Long.class;
        }
        if (type == double.class) {
            return Double.class;
        }
        if (type == float.class) {
            return Float.class;
        }
        if (type == boolean.class) {
            return Boolean.class;
        }
        if (type == short.class) {
            return Short.class;
        }
        if (type == byte.class) {
            return Byte.class;
        }
        return Character.class;
    }

    private record FieldProperty(Module<?> module, ModuleField field, Function<Object, Object> read,
                                 Function<Object, Object> write) implements Property<Object> {

        @Override
        public Object get() {
            return read.apply(field.read(module));
        }

        @Override
        public void set(Object value) {
            if (!writable()) {
                throw new UiException("\"" + field.id + "\" on " + module.type().id() + " isn't client mutable");
            }
            field.write(module, write.apply(value));
            module.markDirty(field.id);
        }

        @Override
        public boolean writable() {
            return field.clientMutable && field.setter != null && write != null;
        }

        @Override
        public void markChanged() {
            module.markDirty(field.id);
        }
    }
}
