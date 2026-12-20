package xyz.volcanobay.empiric.core.circuit;

import xyz.volcanobay.empiric.core.registry.Register;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a class whose {@link Node} methods become circuit node types when the mod registers.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
@Register(registry = NodeTypes.REGISTRY)
public @interface Nodes {

    String value() default "";
}
