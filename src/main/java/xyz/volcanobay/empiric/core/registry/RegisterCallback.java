package xyz.volcanobay.empiric.core.registry;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a static method that registers entries by hand. Its parameters can be {@code Ref<X>}, {@code Supplier<X>},
 * {@link RegistrationContext} or a {@code String}, which gets the namespace.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface RegisterCallback {
}
