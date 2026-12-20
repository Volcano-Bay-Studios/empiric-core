package xyz.volcanobay.empiric.core.registry.fixtures.unrelated;

import xyz.volcanobay.empiric.core.registry.Register;
import xyz.volcanobay.empiric.core.registry.support.Thing;
import xyz.volcanobay.empiric.core.registry.support.Unrelated;

@Register("bystander")
public class Bystander extends Thing {

    @Unrelated
    static void handle(Runnable neverInjected) {
    }
}
