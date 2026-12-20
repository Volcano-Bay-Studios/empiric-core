package xyz.volcanobay.empiric.core.registry.fixtures.cyclebroken;

import xyz.volcanobay.empiric.core.registry.Register;
import xyz.volcanobay.empiric.core.registry.support.Thing;

@Register("b")
public class B extends Thing {

    public B(A a) {
    }
}
