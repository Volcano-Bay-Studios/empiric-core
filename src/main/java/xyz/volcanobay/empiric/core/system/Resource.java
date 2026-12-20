package xyz.volcanobay.empiric.core.system;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a parameter that takes a shared object from {@link SystemScheduler#resources()}. A resource that isn't
 * thread safe pins the method to the main thread.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.PARAMETER)
public @interface Resource {
}
