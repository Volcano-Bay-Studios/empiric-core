package xyz.volcanobay.empiric.core.registry.fixtures.classmodules.repeated;

import xyz.volcanobay.empiric.core.EmpiricEngineTest.TestAttachment;
import xyz.volcanobay.empiric.core.module.Module;
import xyz.volcanobay.empiric.core.registry.Register;

@Register("one")
@Register("two")
public class RepeatedModule extends Module<TestAttachment> {
}
