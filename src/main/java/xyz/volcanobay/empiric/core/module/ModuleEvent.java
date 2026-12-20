package xyz.volcanobay.empiric.core.module;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A key for something that happens to a module. Any mod can create one and fire it through
 * {@link ModuleType#fire}, and other mods listen to it per module type with {@link ModuleType#listen}. Raising it on an
 * attachment with {@link ModuleSystem#raise} reaches every module there that listens, in order.
 */
public final class ModuleEvent<E> {

    private static final AtomicInteger COUNT = new AtomicInteger();
    private static final Map<Class<?>, ModuleEvent<?>> BY_CLASS = new ConcurrentHashMap<>();

    private final String id;
    private final int index;

    private ModuleEvent(String id) {
        this.id = id;
        this.index = COUNT.getAndIncrement();
    }

    public static <E> ModuleEvent<E> create(ModuleId id) {
        return new ModuleEvent<>(id.empiriccore$id());
    }

    /**
     * The event keyed by a payload class. The same class always gives the same event, so {@link Subscribe} methods and
     * {@link ModuleSystem#raise(xyz.volcanobay.empiric.core.attachment.Attachment, Object)} meet on it without sharing a
     * constant. Its id is the class name.
     */
    @SuppressWarnings("unchecked")
    public static <E> ModuleEvent<E> of(Class<E> payload) {
        return (ModuleEvent<E>) BY_CLASS.computeIfAbsent(payload, type -> new ModuleEvent<>(type.getName()));
    }

    public String id() {
        return id;
    }

    int index() {
        return index;
    }

    @Override
    public String toString() {
        return id;
    }
}
