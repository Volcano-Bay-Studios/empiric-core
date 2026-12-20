package xyz.volcanobay.empiric.core.registry.fixtures.callbacks;

import xyz.volcanobay.empiric.core.registry.RegisterCallback;
import xyz.volcanobay.empiric.core.registry.RegistrationContext;
import xyz.volcanobay.empiric.core.registry.support.Thing;

public class Dyn {

    @RegisterCallback
    static void register(RegistrationContext context) {
        for (int i = 0; i < 3; i++) {
            context.register("test:things", "dyn" + i, Thing::new);
        }
    }
}
