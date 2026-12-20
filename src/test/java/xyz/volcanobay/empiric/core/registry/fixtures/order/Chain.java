package xyz.volcanobay.empiric.core.registry.fixtures.order;

import xyz.volcanobay.empiric.core.registry.Register;
import xyz.volcanobay.empiric.core.registry.support.Thing;

public class Chain {

    public static class Left extends Thing {

        public final Right right;

        Left(Right right) {
            this.right = right;
        }
    }

    public static class Right extends Thing {
    }

    @Register("aa")
    static Left aa(Right zz) {
        return new Left(zz);
    }

    @Register("zz")
    static Right zz() {
        return new Right();
    }
}
