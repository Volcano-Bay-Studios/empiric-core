package xyz.volcanobay.empiric.core.module;

import java.lang.annotation.*;

/**
 * Marks a field of a module that holds a sibling module on the same holder. The field type has to be a module class with
 * exactly one registered module type and the same attachment type as the declaring module.
 *
 * <p>The sibling is attached before this module is, and the field is set before {@code onAttach}. When the module is
 * loaded from a save, the field is set after every module of the holder was read, so it isn't set yet in {@code onLoad}.
 * Detaching the sibling detaches this module first. The field is set to null when this module is removed.
 *
 * <p>Fields can be private and inherited. Modules that require each other, directly or through a chain, are an error.
 *
 * <p>The field's type is also subscribed with this one. A type that only has to be on, or that lives on another
 * attachment, goes in {@link ModuleType.Builder#requires} instead.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface Requires {
}
