package xyz.volcanobay.empiric.core.registry.fixtures.factory;

import xyz.volcanobay.empiric.core.registry.support.Thing;

public class Labeled extends Thing {

    public final String label;

    public Labeled(String label) {
        this.label = label;
    }
}
