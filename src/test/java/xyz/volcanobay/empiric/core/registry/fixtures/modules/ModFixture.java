package xyz.volcanobay.empiric.core.registry.fixtures.modules;

import xyz.volcanobay.empiric.core.EmpiricEngineTest.TestAttachment;
import xyz.volcanobay.empiric.core.EmpiricEngineTest.TestAttachmentType;
import xyz.volcanobay.empiric.core.EmpiricEngineTest.TestModule;
import xyz.volcanobay.empiric.core.module.ModuleType;
import xyz.volcanobay.empiric.core.registry.Register;

public class ModFixture {

    public static final TestAttachmentType ATTACHMENT = new TestAttachmentType();

    @Register("x")
    public static final ModuleType<TestModule, TestAttachment> TYPE = ModuleType.builder(TestModule.class, ATTACHMENT, TestModule::new).build();
}
