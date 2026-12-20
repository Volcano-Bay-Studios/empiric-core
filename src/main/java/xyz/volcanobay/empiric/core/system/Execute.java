package xyz.volcanobay.empiric.core.system;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a method of an {@link EmpiricSystem} that runs once per tuple of modules. A parameter can be:
 * <ul>
 * <li>a module class, which is required and is a write unless it has {@link Read}</li>
 * <li>the attachment the modules are on</li>
 * <li>a {@link Resource}</li>
 * <li>a {@link DeltaTime}</li>
 * <li>a {@link CommandBuffer}</li>
 * </ul>
 * All module parameters must be on the same attachment type. A method without module parameters runs once per
 * execution. Use {@link Without} to exclude modules. Attaching, detaching and destroying has to go through the
 * {@link CommandBuffer} unless the method is pinned to the main thread.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface Execute {
}
