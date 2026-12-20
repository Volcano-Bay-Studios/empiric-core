package xyz.volcanobay.empiric.core.registry;

import java.lang.reflect.Type;

/**
 * What the loader that runs the registries has to tell the registry system.
 */
public interface RegistrationPlatform {

    /**
     * The order the platform fires this registry in, lower first, or -1 if entries register the moment they're submitted.
     */
    int rank(String registry);

    /**
     * Breaks ties between entries with no dependency between them, lower first. Platforms that register right away
     * return the order the loader would fire the registries in, so a factory that reads another registry's
     * {@code Ref} sees it filled the same way on every platform. Defaults to {@link #rank}.
     */
    default int order(String registry) {
        return rank(registry);
    }

    /**
     * The loader for a scanned class.
     */
    ClassLoader loader(String className);

    /**
     * Creates the registry for a {@link CreateRegistry} field and returns what the field's Ref holds. Returns null if
     * this platform can't.
     */
    default Object createRegistry(String id, Type fieldRefType) {
        return null;
    }

    /**
     * Makes the adapter for a registry that no adapter was bound for, such as one another mod created after setup.
     * It is asked when an entry names that registry, and again whenever {@link RegistrySystem#resolvePending} runs.
     * The adapter's {@link RegistrationAdapter#registry()} has to be {@code registryId}. Returns null if the registry
     * doesn't exist (yet).
     */
    default RegistrationAdapter<?> adapterFor(String registryId) {
        return null;
    }
}
