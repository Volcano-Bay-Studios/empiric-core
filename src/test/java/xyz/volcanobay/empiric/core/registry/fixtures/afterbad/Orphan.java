package xyz.volcanobay.empiric.core.registry.fixtures.afterbad;

import xyz.volcanobay.empiric.core.registry.Register;
import xyz.volcanobay.empiric.core.registry.support.Thing;

@Register(value = "orphan", after = "nowhere")
public class Orphan extends Thing {
}
