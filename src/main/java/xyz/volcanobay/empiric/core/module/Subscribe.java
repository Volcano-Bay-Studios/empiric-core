package xyz.volcanobay.empiric.core.module;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a module method that handles an event. The method takes one parameter, the payload, and its class picks the
 * event ({@link ModuleEvent#of(Class)}). It runs whenever that event is raised on an attachment that has the module
 * ({@link ModuleSystem#raise}), or fired on the module itself ({@link ModuleType#fire}).
 *
 * <p>{@link #before} and {@link #after} take module type ids. The handler runs before or after every handler of those
 * types. Ids that aren't registered are ignored, so a module can order itself against an optional mod.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface Subscribe {

    String[] before() default {};

    String[] after() default {};
}
