package xyz.volcanobay.empiric.core.module;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.EmpiricEngine;
import xyz.volcanobay.empiric.core.EmpiricEngineTest.TestAttachment;
import xyz.volcanobay.empiric.core.EmpiricEngineTest.TestAttachmentType;
import xyz.volcanobay.empiric.core.data.Data;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlushLeakTest {

    public static final class Counter extends Module<TestAttachment> implements SyncBehavior {

        @Data
        public int value;
    }

    @Test
    void aDetachedModuleLeavesTheQueueEvenWhenTheFilterRejectsIt() {
        EmpiricEngine engine = new EmpiricEngine();
        ModuleSystem modules = engine.modules();
        TestAttachmentType attachmentType = modules.registerAttachment(new TestAttachmentType());
        ModuleType<Counter, TestAttachment> type = modules.register(ModuleType.builder(() -> "test:counter", Counter.class, attachmentType, Counter::new).build());
        modules.subscribe("test", type);
        TestAttachment holder = new TestAttachment(attachmentType);
        Counter module = type.attach(holder);
        module.markDirty();
        assertTrue(module.queued);
        type.detach(holder);
        modules.flushDirty(Side.SERVER, rejected -> false, (dirty, due) -> {
        });
        assertFalse(module.queued);
    }
}
