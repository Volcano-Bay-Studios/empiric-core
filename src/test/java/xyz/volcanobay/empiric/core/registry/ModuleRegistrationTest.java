package xyz.volcanobay.empiric.core.registry;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.EmpiricEngine;
import xyz.volcanobay.empiric.core.EmpiricEngineTest.TestAttachment;
import xyz.volcanobay.empiric.core.EmpiricEngineTest.TestAttachmentType;
import xyz.volcanobay.empiric.core.EmpiricEngineTest.TestModule;
import xyz.volcanobay.empiric.core.module.Module;
import xyz.volcanobay.empiric.core.module.ModuleSystem;
import xyz.volcanobay.empiric.core.module.ModuleType;
import xyz.volcanobay.empiric.core.plugin.EmpiricPlugin;
import xyz.volcanobay.empiric.core.registry.fixtures.classmodules.nokind.OrphanModule;
import xyz.volcanobay.empiric.core.registry.fixtures.classmodules.ok.ThingModule;
import xyz.volcanobay.empiric.core.registry.fixtures.classmodules.repeated.RepeatedModule;
import xyz.volcanobay.empiric.core.registry.fixtures.classmodules.twohooks.TwoHooksModule;
import xyz.volcanobay.empiric.core.registry.fixtures.modules.ModFixture;

import java.util.List;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

class ModuleRegistrationTest {

    @AfterEach
    void resetRefs() {
        TestRefs.reset();
    }

    @Test
    void moduleFieldIsRegisteredWithItsId() {
        EmpiricEngine engine = new EmpiricEngine();
        engine.scan(ModFixture.class, "def");
        engine.bootstrap(List.of(new EmpiricPlugin() {
            @Override
            public void registerAttachments(ModuleSystem modules) {
                modules.registerAttachment(ModFixture.ATTACHMENT);
            }
        }));
        assertSame(ModFixture.TYPE, engine.modules().type("def:x"));
        assertEquals("def:x", ModFixture.TYPE.id());
    }

    @Test
    void idsCanComeLater() {
        TestAttachmentType attachment = new TestAttachmentType();
        ModuleType<TestModule, ?> type = ModuleType.builder(TestModule.class, attachment, TestModule::new).build();
        assertNull(type.id());
        type.assignId("a:b");
        type.assignId("a:b");
        assertThrows(IllegalStateException.class, () -> type.assignId("a:c"));
        ModuleSystem modules = new EmpiricEngine().modules();
        ModuleType<TestModule, ?> unnamed = ModuleType.builder(TestModule.class, attachment, TestModule::new).build();
        assertThrows(IllegalStateException.class, () -> modules.register(unnamed));
    }

    private record Kinds(TestAttachmentType attachment) {

        private <M extends Module<TestAttachment>> ModuleType.Builder<M, TestAttachment, ?> builder(Class<M> moduleClass, Supplier<M> factory) {
                return ModuleType.builder(moduleClass, attachment, factory);
            }
        }

    private static EmpiricEngine classEngine(Class<?> anchor, TestAttachmentType attachment) {
        EmpiricEngine engine = new EmpiricEngine();
        engine.moduleTypes().<TestAttachment>kind(TestAttachment.class, ModuleType.class, new Kinds(attachment)::builder);
        engine.scan(anchor, "def");
        return engine;
    }

    private static void bootstrap(EmpiricEngine engine, TestAttachmentType attachment) {
        engine.bootstrap(List.of(new EmpiricPlugin() {
            @Override
            public void registerAttachments(ModuleSystem modules) {
                modules.registerAttachment(attachment);
            }
        }));
    }

    @Test
    @SuppressWarnings("unchecked")
    void moduleClassIsRegistered() {
        TestAttachmentType attachment = new TestAttachmentType();
        EmpiricEngine engine = classEngine(ThingModule.class, attachment);
        bootstrap(engine, attachment);
        ModuleType<?, ?> thing = engine.modules().type("def:thing");
        assertEquals(ThingModule.class, thing.moduleClass());
        assertSame(thing, engine.modules().typeOf(ThingModule.class));
        assertSame(thing, ThingModule.TYPE.get());
        assertEquals("def:thing", ThingModule.TYPE.id());
        assertEquals(4, thing.diffEvery());
        ModuleType<?, ?> plain = engine.modules().type("def:plain");
        assertEquals(1, plain.diffEvery());
        engine.modules().subscribe("test", thing);
        assertInstanceOf(ThingModule.class, ((ModuleType<ThingModule, TestAttachment>) thing).attach(new TestAttachment(attachment)));
    }

    @Test
    void moduleClassWithoutKindThrows() {
        TestAttachmentType attachment = new TestAttachmentType();
        EmpiricEngine engine = classEngine(OrphanModule.class, attachment);
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> bootstrap(engine, attachment));
        assertTrue(e.getMessage().contains("which has no module kind"), e.getMessage());
    }

    @Test
    void severalModulePropertiesThrow() {
        TestAttachmentType attachment = new TestAttachmentType();
        EmpiricEngine engine = classEngine(TwoHooksModule.class, attachment);
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> bootstrap(engine, attachment));
        assertTrue(e.getMessage().contains("more than one @ModuleProperties"), e.getMessage());
    }

    @Test
    void repeatedRegisterOnModuleClassThrows() {
        TestAttachmentType attachment = new TestAttachmentType();
        EmpiricEngine engine = classEngine(RepeatedModule.class, attachment);
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> bootstrap(engine, attachment));
        assertTrue(e.getMessage().contains("several @Register"), e.getMessage());
    }

    @Test
    void refReportsItsState() {
        Ref<String> ref = Ref.create();
        assertThrows(IllegalStateException.class, ref::get);
        ref.bind("a:b", "value");
        assertEquals("value", ref.get());
        assertEquals("a:b", ref.id());
        assertThrows(IllegalStateException.class, () -> ref.bind("a:b", "other"));
    }
}
