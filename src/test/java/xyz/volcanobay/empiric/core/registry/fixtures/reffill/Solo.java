package xyz.volcanobay.empiric.core.registry.fixtures.reffill;

import xyz.volcanobay.empiric.core.registry.Ref;
import xyz.volcanobay.empiric.core.registry.Register;
import xyz.volcanobay.empiric.core.registry.support.Thing;

@Register("solo")
public class Solo extends Thing {

    public static final Ref<Solo> SELF = Ref.create();
    public static final Ref<Thing> AS_THING = Ref.create();
}
