package xyz.volcanobay.empiric.core.data;

import java.lang.annotation.*;

@Inherited
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface SelfSpec {

    int version() default 0;

    Mode mode() default Mode.REPLACE;
}
