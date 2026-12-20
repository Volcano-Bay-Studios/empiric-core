package xyz.volcanobay.empiric.core.registry.fixtures.variants;

import xyz.volcanobay.empiric.core.registry.Ref;
import xyz.volcanobay.empiric.core.registry.Register;
import xyz.volcanobay.empiric.core.registry.support.Hook;
import xyz.volcanobay.empiric.core.registry.support.Thing;

@Register(value = "red", variant = "red")
@Register(value = "blue", variant = "blue")
public class Colored extends Thing {

    public static final Ref<Colored> RED = Ref.create();
    public static final Ref<Colored> BLUE = Ref.create();

    @Hook
    static String tag(String variant) {
        return "tag-" + variant;
    }
}
