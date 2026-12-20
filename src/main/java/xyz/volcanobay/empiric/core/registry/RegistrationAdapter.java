package xyz.volcanobay.empiric.core.registry;

import java.lang.annotation.Annotation;
import java.lang.reflect.Type;
import java.util.List;
import java.util.function.Supplier;

/**
 * Connects one registry to {@link RegisterCallback annotation based registration}.
 */
public interface RegistrationAdapter<T> {

    /**
     * The registry entries routed here go into, like {@code minecraft:block}.
     */
    String registry();

    /**
     * What the registry holds. Entries whose value is assignable to it route here.
     */
    Class<T> valueType();

    /**
     * Classes whose annotated subclasses route here. Defaults to the value type.
     */
    default List<Class<?>> sourceTypes() {
        return List.of(valueType());
    }

    /**
     * Whether classes and values that name no registry can route here by their type. An adapter that only takes entries
     * naming its registry returns false.
     */
    default boolean routesByType() {
        return true;
    }

    /**
     * The id a class gets when its annotation has none, or null.
     */
    default String idOfClass(Class<?> cls) {
        return null;
    }

    /**
     * The type a class entry produces, for injection and for filling refs. Defaults to the class itself.
     */
    default Type producedType(RegistrationEntry entry) {
        return entry.sourceClass();
    }

    /**
     * Builds the value of a class entry or of a Ref field entry.
     */
    @SuppressWarnings("unchecked")
    default T create(RegistrationEntry entry) {
        return (T) entry.construct(entry.sourceClass());
    }

    /**
     * The id an object carries when its annotation has none, or null.
     */
    default String idOf(T value) {
        return null;
    }

    /**
     * The id a field gets when its annotation has none. Defaults to {@link #idOf(Object)}. Adapters can use the entry to
     * read the field's declared type.
     */
    default String idOf(RegistrationEntry entry, T value) {
        return idOf(value);
    }

    /**
     * Ids of entries that have to be registered before this one, such as the blocks of a block entity.
     */
    default List<String> dependsOn(RegistrationEntry entry) {
        return List.of();
    }

    /**
     * The registry that {@link #dependsOn} ids belong to. Defaults to {@link #registry()}.
     */
    default String dependencyRegistry() {
        return registry();
    }

    /**
     * The annotations of static methods that this adapter reads through {@link RegistrationEntry#hook}. The parameters
     * of those methods are injected, so the entry waits for what they ask for. Methods with other annotations are
     * never touched.
     */
    default List<Class<? extends Annotation>> hookAnnotations() {
        return List.of();
    }

    /**
     * Registers the value. Calls {@code value.get()} exactly once, now or when the platform's registry event runs.
     */
    void register(RegistrationEntry entry, Supplier<T> value);
}
