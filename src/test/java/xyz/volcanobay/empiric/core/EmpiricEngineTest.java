package xyz.volcanobay.empiric.core;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.attachment.Attachment;
import xyz.volcanobay.empiric.core.attachment.AttachmentType;
import xyz.volcanobay.empiric.core.data.Data;
import xyz.volcanobay.empiric.core.data.DataBuffer;
import xyz.volcanobay.empiric.core.data.DataContext;
import xyz.volcanobay.empiric.core.module.*;
import xyz.volcanobay.empiric.core.module.Module;
import xyz.volcanobay.empiric.core.plugin.EmpiricPlugin;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class EmpiricEngineTest {

    public static final class TestAttachmentType extends AttachmentType<TestAttachment, Object> {

        public TestAttachmentType() {
            super("test:holder");
        }

        @Override
        public TestAttachment get(Object key) {
            return null;
        }

        @Override
        public void writeKey(DataBuffer buffer, TestAttachment attachment, DataContext context) {
        }

        @Override
        public TestAttachment readKey(DataBuffer buffer, Side side, DataContext context) {
            return null;
        }
    }

    public static final class TestAttachment implements Attachment {

        private final AttachmentType<?, ?> type;
        private final ModuleHolder modules = new ModuleHolder(this);

        public TestAttachment(AttachmentType<?, ?> type) {
            this.type = type;
        }

        @Override
        public AttachmentType<?, ?> attachmentType() {
            return type;
        }

        @Override
        public ModuleHolder modules() {
            return modules;
        }

        @Override
        public Side side() {
            return Side.SERVER;
        }
    }

    public static final class TestModule extends Module<TestAttachment> implements SyncBehavior {

        @Data
        public int value;
    }

    private static ModuleType<TestModule, TestAttachment> type(TestAttachmentType attachmentType) {
        return ModuleType.builder(() -> "test:a", TestModule.class, attachmentType, TestModule::new).build();
    }

    private static int dirtyCount(ModuleSystem system) {
        int[] count = {0};
        system.flushDirty(Side.SERVER, (module, dirty) -> count[0]++);
        return count[0];
    }

    @Test
    void enginesAreIndependent() {
        EmpiricEngine a = new EmpiricEngine();
        EmpiricEngine b = new EmpiricEngine();
        TestAttachmentType attachmentA = a.modules().registerAttachment(new TestAttachmentType());
        TestAttachmentType attachmentB = b.modules().registerAttachment(new TestAttachmentType());
        ModuleType<TestModule, TestAttachment> typeA = a.modules().register(type(attachmentA));
        ModuleType<TestModule, TestAttachment> typeB = b.modules().register(type(attachmentB));
        assertSame(a.modules(), typeA.system());
        assertSame(b.modules(), typeB.system());
        a.modules().subscribe("test", typeA);
        b.modules().subscribe("test", typeB);

        TestModule module = typeA.attach(new TestAttachment(attachmentA));
        assertNotNull(module);
        module.markDirty();
        assertEquals(1, dirtyCount(a.modules()));
        assertEquals(0, dirtyCount(b.modules()));

        assertThrows(IllegalStateException.class, () -> b.modules().register(typeA));
    }

    @Test
    void bootstrapRegistersAndFreezes() {
        EmpiricEngine engine = new EmpiricEngine();
        TestAttachmentType[] attachment = new TestAttachmentType[1];
        ModuleType<?, ?>[] type = new ModuleType<?, ?>[1];
        EmpiricPlugin plugin = new EmpiricPlugin() {
            @Override
            public void registerAttachments(ModuleSystem modules) {
                attachment[0] = modules.registerAttachment(new TestAttachmentType());
            }

            @Override
            public void registerModules(ModuleSystem modules) {
                type[0] = modules.register(type(attachment[0]));
            }
        };
        engine.bootstrap(List.of(plugin));
        assertTrue(engine.isBootstrapped());
        assertSame(type[0], engine.modules().type("test:a"));
        assertThrows(IllegalStateException.class, () -> engine.modules().register(type(attachment[0])));
        assertThrows(IllegalStateException.class, () -> engine.bootstrap(List.of()));
    }

    @Test
    void unregisteredTypeHasNoSystem() {
        ModuleType<TestModule, TestAttachment> type = type(new TestAttachmentType());
        assertThrows(IllegalStateException.class, type::system);
    }
}
