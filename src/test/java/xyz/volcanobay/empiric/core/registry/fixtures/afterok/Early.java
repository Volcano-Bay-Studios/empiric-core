package xyz.volcanobay.empiric.core.registry.fixtures.afterok;

import xyz.volcanobay.empiric.core.registry.Register;
import xyz.volcanobay.empiric.core.registry.support.Thing;

@Register(value = "early", after = "late")
public class Early extends Thing {
}
