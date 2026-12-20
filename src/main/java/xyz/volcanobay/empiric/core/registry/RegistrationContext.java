package xyz.volcanobay.empiric.core.registry;

import java.util.function.Supplier;

/**
 * Given to {@link RegisterCallback} methods to register entries by hand.
 */
public interface RegistrationContext {

    /**
     * Submits an entry to the adapter of a registry. The namespace of the id may be left out. The value is only asked
     * for when the adapter wants it.
     *
     * @return the ref that is bound when the value is created
     */
    <T> Ref<T> register(String registryId, String id, Supplier<?> value);
}
