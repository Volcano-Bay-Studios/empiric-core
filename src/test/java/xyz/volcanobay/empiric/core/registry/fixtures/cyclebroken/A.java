package xyz.volcanobay.empiric.core.registry.fixtures.cyclebroken;

import xyz.volcanobay.empiric.core.registry.Ref;
import xyz.volcanobay.empiric.core.registry.Register;
import xyz.volcanobay.empiric.core.registry.support.Thing;

@Register("a")
public class A extends Thing {

    public A(Ref<B> b) {
    }
}
