package xyz.volcanobay.empiric.core.registry;

import xyz.volcanobay.empiric.core.data.SpecRegistry;
import xyz.volcanobay.empiric.core.data.spec.PolymorphicSpec;

import java.util.List;
import java.util.function.Supplier;

/**
 * Registers a class as a subtype of the polymorphic spec of one of its supertypes. It only takes entries that name its
 * registry, and the polymorphic spec has to exist already, created with {@link SpecRegistry#polymorphic(Class)} in the
 * plugin's specs phase. The entry's full id is the id the class is written with. Entries are registered in the specs
 * phase.
 */
@SuppressWarnings({"rawtypes", "unchecked"})
public final class PolymorphicAdapter implements RegistrationAdapter<Object> {

    public static final String REGISTRY = "empiric-core:polymorphic";

    private final SpecRegistry specs;

    public PolymorphicAdapter(SpecRegistry specs) {
        this.specs = specs;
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
        return xyz.volcanobay.empiric.core.system.SystemScheduler.snakeCase(cls.getSimpleName());
    }

    @Override
    public Object create(RegistrationEntry entry) {
        if (entry.source() != RegistrationEntry.Kind.CLASS) {
            throw new IllegalStateException(entry.describe() + " is not a class, only classes can be registered as polymorphic subtypes");
        }
        return entry.sourceClass();
    }

    @Override
    public void register(RegistrationEntry entry, Supplier<Object> value) {
        Class<?> type = (Class<?>) value.get();
        PolymorphicSpec polymorphic = specs.polymorphicOf(type);
        polymorphic.register(entry.id(), type);
    }
}
