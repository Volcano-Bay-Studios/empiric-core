package xyz.volcanobay.empiric.core.registry.fixtures.aftercross;

import xyz.volcanobay.empiric.core.registry.Register;
import xyz.volcanobay.empiric.core.registry.support.R1Thing;

@Register(value = "mine", after = "other")
public class Mine extends R1Thing {
}
