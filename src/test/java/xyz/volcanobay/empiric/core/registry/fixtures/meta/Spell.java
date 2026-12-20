package xyz.volcanobay.empiric.core.registry.fixtures.meta;

import xyz.volcanobay.empiric.core.registry.Register;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

@Register(registry = "test:spells")
@Retention(RetentionPolicy.RUNTIME)
public @interface Spell {
    String value();
}
