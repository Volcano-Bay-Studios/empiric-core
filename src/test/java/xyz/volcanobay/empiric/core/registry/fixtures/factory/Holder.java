package xyz.volcanobay.empiric.core.registry.fixtures.factory;

import xyz.volcanobay.empiric.core.registry.Ref;
import xyz.volcanobay.empiric.core.registry.Register;

public class Holder {

    @Register("a")
    public static final Ref<Labeled> A = Ref.of(() -> new Labeled("one"));

    @Register("b")
    public static final Ref<Labeled> B = Ref.of(() -> new Labeled("two"));

    @Register("c")
    public static final Ref<Labeled> C = Ref.of(() -> new Labeled(A.get().label + "-three"));
}
