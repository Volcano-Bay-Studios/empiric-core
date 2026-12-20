package xyz.volcanobay.empiric.core.registry.fixtures.crossmod;

import xyz.volcanobay.empiric.core.registry.Register;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

@Register(registry = "test:widgets")
@Retention(RetentionPolicy.RUNTIME)
public @interface Widgety {

    String value();
}
