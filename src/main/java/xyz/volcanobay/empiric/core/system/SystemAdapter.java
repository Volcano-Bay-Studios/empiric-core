package xyz.volcanobay.empiric.core.system;

import xyz.volcanobay.empiric.core.registry.RegistrationAdapter;
import xyz.volcanobay.empiric.core.registry.RegistrationEntry;

import java.util.List;
import java.util.function.Supplier;

/**
 * Adds classes with {@link EmpiricSystem} to a {@link SystemScheduler}. It only takes entries that name its registry.
 */
public final class SystemAdapter implements RegistrationAdapter<Object> {

    public static final String REGISTRY = "empiric_core:system";

    private final SystemScheduler scheduler;

    public SystemAdapter(SystemScheduler scheduler) {
        this.scheduler = scheduler;
    }

    @Override
    public String registry() {
        return REGISTRY;
    }

    @Override
    public Class<Object> valueType() {
        return Object.class;
    }

    @Override
    public List<Class<?>> sourceTypes() {
        return List.of(Object.class);
    }

    @Override
    public boolean routesByType() {
        return false;
    }

    @Override
    public String idOfClass(Class<?> cls) {
        return SystemScheduler.snakeCase(cls.getSimpleName());
    }

    @Override
    public void register(RegistrationEntry entry, Supplier<Object> value) {
        scheduler.add(value.get(), entry.id());
    }
}
