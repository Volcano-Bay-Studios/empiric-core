package xyz.volcanobay.empiric.core.registry.fixtures.declared;

import xyz.volcanobay.empiric.core.registry.Ref;
import xyz.volcanobay.empiric.core.registry.Register;
import xyz.volcanobay.empiric.core.registry.fixtures.factory.Labeled;

public class Ordered {

    @Register("zeta")
    public static final Ref<Labeled> ZETA = Ref.of(() -> new Labeled("zeta"));

    @Register("alpha")
    public static final Ref<Labeled> ALPHA = Ref.of(() -> new Labeled("alpha"));

    @Register("mid")
    public static final Ref<Labeled> MID = Ref.of(() -> new Labeled("mid"));
}
