package xyz.volcanobay.empiric.core.registry.fixtures.cycle;

import xyz.volcanobay.empiric.core.registry.Register;
import xyz.volcanobay.empiric.core.registry.support.Thing;

@Register("a")
public class A extends Thing {

    public A(B b) {
    }
}
