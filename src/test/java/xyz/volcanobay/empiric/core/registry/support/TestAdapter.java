package xyz.volcanobay.empiric.core.registry.support;

import xyz.volcanobay.empiric.core.registry.RegistrationAdapter;
import xyz.volcanobay.empiric.core.registry.RegistrationEntry;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

public class TestAdapter<T> implements RegistrationAdapter<T> {

    public final Map<String, Object> registered = new LinkedHashMap<>();
    private final String registry;
    private final Class<T> valueType;

    public TestAdapter(String registry, Class<T> valueType) {
        this.registry = registry;
        this.valueType = valueType;
    }

    @Override
    public String registry() {
        return registry;
    }

    @Override
    public Class<T> valueType() {
        return valueType;
    }

    @Override
    public void register(RegistrationEntry entry, Supplier<T> value) {
        registered.put(entry.id(), value.get());
    }
}
