package xyz.volcanobay.empiric.core.system;

import xyz.volcanobay.empiric.core.module.Side;

import java.lang.reflect.RecordComponent;
import java.util.*;

/**
 * Objects that systems take through {@link Resource} parameters. Put resources before the systems are built.
 * <p>
 * Each side has its own resources, because the server and the client run their systems on different threads at the
 * same time. A resource put without a side is shared by both, so it has to be thread safe. A unit gets the resource
 * of its own side when there is one, and the shared one otherwise.
 * <p>
 * A type is thread safe when it has {@link ThreadSafe}, when it is a record made of primitives, strings, enums and
 * other thread safe records, or when it was registered with {@link #threadSafe(Class)}. Systems that take any other
 * resource run on the main thread of their side.
 */
public final class Resources {

    private final Map<Class<?>, Object> shared = new HashMap<>();
    private final Map<Side, Map<Class<?>, Object>> bySide = new EnumMap<>(Side.class);
    private final Set<Class<?>> registered = new HashSet<>();
    private final Map<Class<?>, Boolean> cache = new HashMap<>();

    /**
     * Puts a resource that both sides share.
     *
     * @throws IllegalArgumentException if the type isn't thread safe. Give each side its own with {@link #put(Side, Class, Object)}
     */
    public synchronized <T> void put(Class<T> type, T value) {
        if (!isThreadSafe(type)) {
            throw new IllegalArgumentException(type.getName() + " isn't thread safe, so both sides can't share one. Put one per side with put(Side, Class, Object)");
        }
        shared.put(type, value);
    }

    public synchronized <T> void put(Side side, Class<T> type, T value) {
        if (side == Side.NONE) {
            throw new IllegalArgumentException("Resources can't be put on side NONE");
        }
        bySide.computeIfAbsent(side, key -> new HashMap<>()).put(type, value);
    }

    public synchronized void remove(Class<?> type) {
        shared.remove(type);
    }

    public synchronized void remove(Side side, Class<?> type) {
        Map<Class<?>, Object> values = bySide.get(side);
        if (values != null) {
            values.remove(type);
        }
    }

    /**
     * The shared resource stored under the type, or one that is assignable to it. Null if there is none.
     */
    public synchronized <T> T get(Class<T> type) {
        return find(shared, type);
    }

    /**
     * The side's resource stored under the type, or one assignable to it, falling back to the shared ones. Null if
     * there is none.
     */
    public synchronized <T> T get(Side side, Class<T> type) {
        Map<Class<?>, Object> values = bySide.get(side);
        if (values != null) {
            T found = find(values, type);
            if (found != null) {
                return found;
            }
        }
        return find(shared, type);
    }

    @SuppressWarnings("unchecked")
    private static <T> T find(Map<Class<?>, Object> values, Class<T> type) {
        Object value = values.get(type);
        if (value != null) {
            return (T) value;
        }
        for (Map.Entry<Class<?>, Object> entry : values.entrySet()) {
            if (type.isAssignableFrom(entry.getKey())) {
                return (T) entry.getValue();
            }
        }
        return null;
    }

    public synchronized void threadSafe(Class<?> type) {
        registered.add(type);
        cache.clear();
    }

    public synchronized boolean isThreadSafe(Class<?> type) {
        Boolean known = cache.get(type);
        if (known != null) {
            return known;
        }
        boolean result = registered.contains(type) || type.isAnnotationPresent(ThreadSafe.class) || isSafeRecord(type, new HashSet<>());
        cache.put(type, result);
        return result;
    }

    private boolean isSafeRecord(Class<?> type, Set<Class<?>> visiting) {
        if (!type.isRecord()) {
            return false;
        }
        if (!visiting.add(type)) {
            return true;
        }
        for (RecordComponent component : type.getRecordComponents()) {
            Class<?> componentType = component.getType();
            boolean safe = componentType.isPrimitive() || componentType == String.class || componentType.isEnum() || registered.contains(componentType) || componentType.isAnnotationPresent(ThreadSafe.class) || isSafeRecord(componentType, visiting);
            if (!safe) {
                return false;
            }
        }
        return true;
    }
}
