package xyz.volcanobay.empiric.core.module;

import java.lang.annotation.*;

/**
 * Marks a field of a child module that holds the module it hangs under, which is {@code module.children().parent()}. The
 * field type is a module class, or {@code Module<?>} to accept any parent.
 *
 * <p>The field is set before {@code onAttach} and {@code onLoad}. Attaching the module to a holder that isn't a module's
 * children, or under a parent that isn't an instance of the field type, throws an {@link IllegalStateException}. The
 * field is set to null when the module is removed.
 *
 * <p>Subscribing to the module also subscribes to the parent's type, as long as the field type has exactly one
 * registered module type.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface Parent {
}
