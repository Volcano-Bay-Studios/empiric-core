package xyz.volcanobay.empiric.core.registry.fixtures.rankslazy;

import xyz.volcanobay.empiric.core.registry.Ref;
import xyz.volcanobay.empiric.core.registry.Register;
import xyz.volcanobay.empiric.core.registry.support.R1Thing;

@Register("one")
public class One extends R1Thing {

    public One(Ref<Two> two) {
    }
}
