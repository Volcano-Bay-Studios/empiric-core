package xyz.volcanobay.empiric.core.system;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a module parameter of an {@link Execute} method that the method only reads, so it can run alongside other
 * systems that read the same module.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.PARAMETER)
public @interface Read {
}
