package xyz.volcanobay.empiric.core.registry.fixtures.loading;

import xyz.volcanobay.empiric.core.registry.Register;
import xyz.volcanobay.empiric.core.registry.support.LoadFlag;
import xyz.volcanobay.empiric.core.registry.support.Thing;

@Register("lazy")
public class Lazy extends Thing {

    static {
        LoadFlag.loaded = true;
    }

    @Register("field")
    static final Thing FIELD = new Thing();

    @Register("method")
    static Thing make() {
        return new Thing();
    }
}
