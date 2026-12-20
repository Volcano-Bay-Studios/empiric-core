package xyz.volcanobay.empiric.core.registry;

import java.lang.annotation.*;

/**
 * Registers the annotated class, static field or static method. A class is built by its registry adapter, a field
 * or method supplies the value itself. The entry goes to the adapter that handles the class or value type.
 * <p>
 * An annotation type annotated with {@code @Register(registry = "x")} is a meta annotation. Using it means
 * {@code @Register(value = <its value() element>, registry = "x", variant = <its variant() element>)}.
 */
@Retention(RetentionPolicy.RUNTIME)
@Repeatable(Registers.class)
@Target({ElementType.TYPE, ElementType.FIELD, ElementType.METHOD, ElementType.ANNOTATION_TYPE})
public @interface Register {

    /**
     * The id, with or without a namespace. Empty takes the id from the object itself, which only fields allow.
     */
    String value() default "";

    /**
     * The registry to use, for when the type alone doesn't pick one. Empty routes by type.
     */
    String registry() default "";

    String variant() default "";

    /**
     * Ids this entry registers after. The namespace may be left out.
     */
    String[] after() default {};
}
