package xyz.volcanobay.empiric.core.registry.fixtures.rankslazy;

import xyz.volcanobay.empiric.core.registry.Ref;
import xyz.volcanobay.empiric.core.registry.Register;
import xyz.volcanobay.empiric.core.registry.support.R2Thing;

@Register("two")
public class Two extends R2Thing {

    public static final Ref<Two> SELF = Ref.create();
}
