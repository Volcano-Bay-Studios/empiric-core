package xyz.volcanobay.empiric.core.module;

import xyz.volcanobay.empiric.core.data.DataException;
import xyz.volcanobay.empiric.core.data.layout.Accessors;

import java.lang.annotation.Annotation;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

final class ModuleDependency {

    private final Class<?> type;
    private final String name;
    private final Accessors.ObjectSetter setter;

    private ModuleDependency(Field field) {
        this.type = field.getType();
        this.name = field.getDeclaringClass().getName() + "." + field.getName();
        if (!Module.class.isAssignableFrom(type)) {
            throw new DataException(name + " has to be a module class");
        }
        if (Modifier.isStatic(field.getModifiers()) || Modifier.isFinal(field.getModifiers())) {
            throw new DataException(name + " can't be static or final");
        }
        this.setter = bind(field);
    }

    static ModuleDependency[] scan(Class<?> moduleClass, Class<? extends Annotation> annotation) {
        List<ModuleDependency> found = new ArrayList<>();
        for (Class<?> type = moduleClass; type != null && type != Module.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (field.isAnnotationPresent(annotation)) {
                    found.add(new ModuleDependency(field));
                }
            }
        }
        return found.toArray(new ModuleDependency[0]);
    }

    private static Accessors.ObjectSetter bind(Field field) {
        MethodHandles.Lookup lookup;
        try {
            lookup = MethodHandles.privateLookupIn(field.getDeclaringClass(), MethodHandles.lookup());
        } catch (IllegalAccessException e) {
            field.setAccessible(true);
            lookup = MethodHandles.lookup();
        }
        try {
            MethodHandle set = lookup.unreflectSetter(field);
            set = set.asType(MethodType.methodType(void.class, Object.class, Object.class));
            return Accessors.bind(Accessors.ObjectSetter.class, set);
        } catch (IllegalAccessException e) {
            throw new DataException("Can't access " + field.getDeclaringClass().getName() + "." + field.getName(), e);
        }
    }

    Class<?> type() {
        return type;
    }

    String name() {
        return name;
    }

    void set(Module<?> module, Object value) {
        setter.set(module, value);
    }
}
