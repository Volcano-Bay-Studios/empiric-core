package xyz.volcanobay.empiric.core.registry.fixtures.classmodules.ok;

import xyz.volcanobay.empiric.core.EmpiricEngineTest.TestAttachment;
import xyz.volcanobay.empiric.core.module.ModuleProperties;
import xyz.volcanobay.empiric.core.module.ModuleType;
import xyz.volcanobay.empiric.core.registry.Ref;
import xyz.volcanobay.empiric.core.registry.Register;

@Register("thing")
public class ThingModule extends AbstractThing<TestAttachment> {

    public static final Ref<ModuleType<ThingModule, ?>> TYPE = Ref.create();

    @ModuleProperties
    static void configure(ModuleType.Builder<ThingModule, TestAttachment, ?> builder) {
        builder.diffEvery(4);
    }
}
