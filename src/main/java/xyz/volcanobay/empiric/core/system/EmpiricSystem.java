package xyz.volcanobay.empiric.core.system;

import xyz.volcanobay.empiric.core.module.Side;
import xyz.volcanobay.empiric.core.registry.Register;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a class whose {@link Execute} methods run over modules every time the platform runs the system's phase.
 * Classes found by a registry scan are created through their injectable constructor and added to the scheduler.
 * Other classes go through {@link SystemScheduler#add(Object)}.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
@Register(registry = SystemAdapter.REGISTRY)
public @interface EmpiricSystem {

    /**
     * The system id. Empty uses the class name in snake case.
     */
    String value() default "";

    /**
     * Ids of systems this one runs before. A missing namespace is taken from this system's id.
     */
    String[] before() default {};

    /**
     * Ids of systems this one runs after. A missing namespace is taken from this system's id.
     */
    String[] after() default {};

    /**
     * A label for tools that list systems.
     */
    String group() default "";

    /**
     * The phase the platform runs this system in. See {@link SystemPhase}.
     */
    String phase() default SystemPhase.DEFAULT;

    /**
     * The sides the system runs on.
     */
    Side[] sides() default {Side.SERVER};
}
