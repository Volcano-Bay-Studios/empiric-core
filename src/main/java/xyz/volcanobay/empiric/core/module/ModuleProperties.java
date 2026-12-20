package xyz.volcanobay.empiric.core.module;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks the static method of a module class registered with {@code @Register} that sets up its module type. The first
 * parameter takes the {@link ModuleType.Builder}, and the other parameters are injected as in other registration hooks.
 * A class can have only one.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface ModuleProperties {
}
