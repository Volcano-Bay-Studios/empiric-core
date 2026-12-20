package xyz.volcanobay.empiric.core.system;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a method of an {@link EmpiricSystem} that is called on the main thread when a flush finds that synced fields
 * of a module changed. The method takes exactly one module parameter, and may also take the attachment and
 * {@link Resource} parameters.
 * <p>
 * It only covers synced fields, and it is called when the flush runs, not when the field is written. It fires for
 * local changes that a flush finds, so on the client it does not see updates sent by the server.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface OnMutate {

    /**
     * The synced field ids to watch. Empty means any synced field.
     */
    String[] value() default {};
}
