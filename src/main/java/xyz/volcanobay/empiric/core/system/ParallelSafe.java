package xyz.volcanobay.empiric.core.system;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * States that a method or every method of a system is safe on worker threads, even though it takes a type the platform
 * pins to the main thread or a resource that isn't marked thread safe. {@link MainThread} still wins.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
public @interface ParallelSafe {
}
