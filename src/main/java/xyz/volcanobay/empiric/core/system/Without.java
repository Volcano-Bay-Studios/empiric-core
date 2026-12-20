package xyz.volcanobay.empiric.core.system;

import xyz.volcanobay.empiric.core.module.Module;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Skips the attachments that have any of these modules.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface Without {

    Class<? extends Module<?>>[] value();
}
