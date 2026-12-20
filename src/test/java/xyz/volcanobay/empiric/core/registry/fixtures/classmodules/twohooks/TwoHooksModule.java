package xyz.volcanobay.empiric.core.registry.fixtures.classmodules.twohooks;

import xyz.volcanobay.empiric.core.EmpiricEngineTest.TestAttachment;
import xyz.volcanobay.empiric.core.module.Module;
import xyz.volcanobay.empiric.core.module.ModuleProperties;
import xyz.volcanobay.empiric.core.module.ModuleType;
import xyz.volcanobay.empiric.core.registry.Register;

@Register("two")
public class TwoHooksModule extends Module<TestAttachment> {

    @ModuleProperties
    static void first(ModuleType.Builder<TwoHooksModule, TestAttachment, ?> builder) {
    }

    @ModuleProperties
    static void second(ModuleType.Builder<TwoHooksModule, TestAttachment, ?> builder) {
    }
}
