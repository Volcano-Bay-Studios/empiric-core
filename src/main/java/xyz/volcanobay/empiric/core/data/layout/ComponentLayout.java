package xyz.volcanobay.empiric.core.data.layout;

import xyz.volcanobay.empiric.core.data.Data;
import xyz.volcanobay.empiric.core.data.DataException;

import java.lang.annotation.Annotation;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.HashMap;
import java.util.Map;

/**
 * A component of a record, described the way a {@link FieldLayout} describes a field of a class.
 */
public final class ComponentLayout {

    private final String name;
    private final String id;
    private final Class<?> type;
    private final Type genericType;
    private final Data data;
    private final Map<Class<? extends Annotation>, Annotation> annotations = new HashMap<>();
    private final Accessors.ObjectGetter getter;

    ComponentLayout(Class<?> owner, RecordComponent component) {
        this.name = component.getName();
        this.type = component.getType();
        this.genericType = component.getGenericType();
        for (Annotation annotation : component.getAnnotations()) {
            annotations.put(annotation.annotationType(), annotation);
        }
        try {
            for (Annotation annotation : owner.getDeclaredField(name).getAnnotations()) {
                annotations.putIfAbsent(annotation.annotationType(), annotation);
            }
        } catch (NoSuchFieldException ignored) {
        }
        this.data = (Data) annotations.get(Data.class);
        this.id = data == null || data.id().isEmpty() ? name : data.id();
        try {
            MethodHandles.Lookup lookup;
            try {
                lookup = MethodHandles.privateLookupIn(owner, MethodHandles.lookup());
            } catch (IllegalAccessException e) {
                lookup = MethodHandles.lookup();
            }
            component.getAccessor().setAccessible(true);
            this.getter = Accessors.bind(Accessors.ObjectGetter.class, lookup.unreflect(component.getAccessor()));
        } catch (IllegalAccessException e) {
            throw new DataException("Can't access record component " + owner.getName() + "." + name, e);
        }
    }

    public String name() {
        return name;
    }

    public String id() {
        return id;
    }

    public Class<?> type() {
        return type;
    }

    public Type genericType() {
        return genericType;
    }

    /**
     * The {@link Data} on the component or its field, or null if it has none.
     */
    public Data data() {
        return data;
    }

    /**
     * The annotation of the given type on the component or its field, or null if it has none.
     */
    public <A extends Annotation> A annotation(Class<A> type) {
        return type.cast(annotations.get(type));
    }

    public Accessors.ObjectGetter getter() {
        return getter;
    }
}
