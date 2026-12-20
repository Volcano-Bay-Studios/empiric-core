package xyz.volcanobay.empiric.core.data.layout;

import xyz.volcanobay.empiric.core.data.Data;
import xyz.volcanobay.empiric.core.data.DataException;
import xyz.volcanobay.empiric.core.data.Doc;
import xyz.volcanobay.empiric.core.data.Range;

import java.lang.annotation.Annotation;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.util.HashMap;
import java.util.Map;

public final class FieldLayout {

    private final Field field;
    private final Data data;
    private final String id;
    private final String[] aliases;
    private final boolean isStatic;
    private final boolean isFinal;
    private final MethodHandle getter;
    private final MethodHandle setter;
    private final String doc;
    private final Range range;
    private final Map<Class<? extends Annotation>, Annotation> annotations = new HashMap<>();

    FieldLayout(Field field, Data data) {
        this.field = field;
        this.data = data;
        this.id = data.id().isEmpty() ? field.getName() : data.id();
        this.aliases = data.aliases();
        Doc doc = field.getAnnotation(Doc.class);
        this.doc = doc == null ? "" : doc.value();
        this.range = field.getAnnotation(Range.class);
        for (Annotation annotation : field.getAnnotations()) {
            annotations.put(annotation.annotationType(), annotation);
        }
        this.isStatic = Modifier.isStatic(field.getModifiers());
        this.isFinal = Modifier.isFinal(field.getModifiers());
        if (data.clientMutable() && isStatic) {
            throw new DataException(describe() + " is static and can't be client mutable, static data is never synced");
        }
        if (data.clientMutable() && !data.sync()) {
            throw new DataException(describe() + " is client mutable but doesn't sync");
        }
        if (data.delta() && (isStatic || !data.sync() || data.clientMutable() || data.optional())) {
            throw new DataException(describe() + " is a delta field, which has to sync, can't be static, client mutable or optional (mark its entries with Module.markDirty(field, key) instead)");
        }
        if (data.interval() < 0 || data.interval() > 0 && !data.sync()) {
            throw new DataException(describe() + " has a sync interval of " + data.interval() + (data.sync() ? ", it can't be negative" : " but doesn't sync"));
        }
        if (isFinal && field.getType().isPrimitive()) {
            throw new DataException(describe() + " is a final primitive and can't be read into");
        }
        MethodHandles.Lookup lookup = lookup(field);
        Class<?> storage = field.getType().isPrimitive() ? field.getType() : Object.class;
        try {
            MethodHandle get = lookup.unreflectGetter(field);
            get = isStatic ? MethodHandles.dropArguments(get, 0, Object.class) : get.asType(get.type().changeParameterType(0, Object.class));
            this.getter = get.asType(MethodType.methodType(storage, Object.class));
            if (isFinal) {
                this.setter = null;
            } else {
                MethodHandle set = lookup.unreflectSetter(field);
                set = isStatic ? MethodHandles.dropArguments(set, 0, Object.class) : set.asType(set.type().changeParameterType(0, Object.class));
                this.setter = set.asType(MethodType.methodType(void.class, Object.class, storage));
            }
        } catch (IllegalAccessException e) {
            throw new DataException("Can't access " + describe(), e);
        }
    }

    private static MethodHandles.Lookup lookup(Field field) {
        try {
            return MethodHandles.privateLookupIn(field.getDeclaringClass(), MethodHandles.lookup());
        } catch (IllegalAccessException e) {
            field.setAccessible(true);
            return MethodHandles.lookup();
        }
    }

    public String describe() {
        return field.getDeclaringClass().getName() + "." + field.getName();
    }

    /**
     * The annotation of the given type on the field, or null if it has none.
     */
    public <A extends Annotation> A annotation(Class<A> annotationType) {
        return annotationType.cast(annotations.get(annotationType));
    }

    public String name() {
        return field.getName();
    }

    public Field field() {
        return field;
    }

    public Data data() {
        return data;
    }

    public String id() {
        return id;
    }

    public String[] aliases() {
        return aliases;
    }

    public boolean isStatic() {
        return isStatic;
    }

    public boolean isFinal() {
        return isFinal;
    }

    public boolean primitive() {
        return field.getType().isPrimitive();
    }

    public Class<?> type() {
        return field.getType();
    }

    public Type genericType() {
        return field.getGenericType();
    }

    public boolean save() {
        return data.save();
    }

    public boolean sync() {
        return data.sync() && !isStatic;
    }

    /**
     * Whether flushes compare this field with what was last sent to find changes.
     */
    public boolean watch() {
        return !isStatic && data.sync() && !data.delta() && data.track();
    }

    public boolean clientMutable() {
        return data.clientMutable();
    }

    public boolean delta() {
        return data.delta();
    }

    public int interval() {
        return data.interval();
    }

    public boolean optional() {
        return data.optional();
    }

    public MethodHandle getter() {
        return getter;
    }

    public MethodHandle setter() {
        return setter;
    }

    /**
     * The field's {@link Doc} text, or empty.
     */
    public String doc() {
        return doc;
    }

    /**
     * The field's {@link Range}, or null.
     */
    public Range range() {
        return range;
    }
}
