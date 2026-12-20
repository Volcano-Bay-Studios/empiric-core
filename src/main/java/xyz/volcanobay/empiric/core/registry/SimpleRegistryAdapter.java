package xyz.volcanobay.empiric.core.registry;

import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * A {@link RegistrationAdapter} for one value type, made from a function that registers the value. It covers the
 * adapters that only differ in what they register and where. Add {@link #named} for values that carry their own id,
 * so an id in the annotation has to match it, {@link #ids} for ids built from the entry and {@link #created} for
 * values that are built from a {@code Ref} field or a class.
 */
public final class SimpleRegistryAdapter<T> implements RegistrationAdapter<T> {

    private final String registryId;
    private final Class<T> valueType;
    private final BiConsumer<RegistrationEntry, T> registerer;
    private BiFunction<RegistrationEntry, T, String> ids = (entry, value) -> null;
    private Function<RegistrationEntry, T> creator;
    private boolean checkNames;

    private SimpleRegistryAdapter(String registryId, Class<T> valueType, BiConsumer<RegistrationEntry, T> registerer) {
        this.registryId = registryId;
        this.valueType = valueType;
        this.registerer = registerer;
    }

    public static <T> SimpleRegistryAdapter<T> of(String registryId, Class<T> valueType, BiConsumer<RegistrationEntry, T> registerer) {
        return new SimpleRegistryAdapter<>(registryId, valueType, registerer);
    }

    static <T> SimpleRegistryAdapter<T> of(String registryId, Class<T> valueType, SimpleRegistry<T> registry) {
        return of(registryId, valueType, (entry, value) -> registry.register(entry.id(), value));
    }

    public SimpleRegistryAdapter<T> named(Function<T, String> id) {
        this.ids = (entry, value) -> id.apply(value);
        this.checkNames = true;
        return this;
    }

    public SimpleRegistryAdapter<T> ids(BiFunction<RegistrationEntry, T, String> ids) {
        this.ids = ids;
        return this;
    }

    public SimpleRegistryAdapter<T> created(Function<RegistrationEntry, T> creator) {
        this.creator = creator;
        return this;
    }

    @Override
    public String registry() {
        return registryId;
    }

    @Override
    public Class<T> valueType() {
        return valueType;
    }

    @Override
    public String idOf(RegistrationEntry entry, T value) {
        return ids.apply(entry, value);
    }

    @Override
    public T create(RegistrationEntry entry) {
        return creator == null ? RegistrationAdapter.super.create(entry) : creator.apply(entry);
    }

    @Override
    public void register(RegistrationEntry entry, Supplier<T> value) {
        T registered = value.get();
        if (checkNames) {
            String id = ids.apply(entry, registered);
            if (!entry.isNamed(id)) {
                throw new IllegalStateException(entry + " is registered as " + entry.id() + ", but the value has the id " + id);
            }
        }
        registerer.accept(entry, registered);
    }
}
