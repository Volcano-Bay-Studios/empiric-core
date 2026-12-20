package xyz.volcanobay.empiric.core.registry;

import xyz.volcanobay.empiric.core.data.Spec;
import xyz.volcanobay.empiric.core.data.SpecRegistry;

import java.lang.reflect.Type;
import java.util.List;
import java.util.function.Supplier;

/**
 * Registers {@link Spec} fields and methods for the raw type argument of their declared type, as in
 * {@code @Register static final Spec<Foo> FOO = ...}. Entries are registered in the specs phase.
 */
@SuppressWarnings({"rawtypes", "unchecked"})
public final class SpecAdapter implements RegistrationAdapter<Spec> {

    public static final String REGISTRY = "empiric-core:spec";

    private final SpecRegistry specs;

    public SpecAdapter(SpecRegistry specs) {
        this.specs = specs;
    }

    @Override
    public String registry() {
        return REGISTRY;
    }

    @Override
    public Class<Spec> valueType() {
        return Spec.class;
    }

    @Override
    public List<Class<?>> sourceTypes() {
        return List.of();
    }

    @Override
    public String idOf(RegistrationEntry entry, Spec value) {
        Type argument = Types.arg(entry.targetType(), 0);
        return argument == null ? null : "empiric-core:" + Types.erasure(argument).getName();
    }

    @Override
    public void register(RegistrationEntry entry, Supplier<Spec> value) {
        Type argument = Types.arg(entry.targetType(), 0);
        if (argument == null) {
            throw new IllegalStateException(entry.describe() + " needs the type its spec is for, as in Spec<Foo>");
        }
        specs.register((Class) Types.erasure(argument), value.get());
    }
}
