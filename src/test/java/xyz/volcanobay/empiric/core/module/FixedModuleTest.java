package xyz.volcanobay.empiric.core.module;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.EmpiricEngine;
import xyz.volcanobay.empiric.core.EmpiricEngineTest.TestAttachment;
import xyz.volcanobay.empiric.core.EmpiricEngineTest.TestAttachmentType;
import xyz.volcanobay.empiric.core.data.Data;
import xyz.volcanobay.empiric.core.data.tree.DataNode;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class FixedModuleTest {

    public static final class Config extends Module<TestAttachment> {

        @Data
        public int size = 3;
        @Data
        public String name = "default";
        int attaches;

        @Override
        protected void onAttach() {
            attaches++;
        }
    }

    private ModuleSystem modules;
    private TestAttachmentType attachmentType;
    private ModuleType<Config, TestAttachment> type;

    @BeforeEach
    void setUp() {
        EmpiricEngine engine = new EmpiricEngine();
        modules = engine.modules();
        attachmentType = modules.registerAttachment(new TestAttachmentType());
        type = modules.register(ModuleType.builder(() -> "test:config", Config.class, attachmentType, Config::new).build());
    }

    @Test
    void readsDataAndKeepsDefaults() {
        TestAttachment attachment = new TestAttachment(attachmentType);
        List<String> problems = new ArrayList<>();
        Config config = modules.fixed(attachment, type, DataNode.object().put("size", DataNode.of(9L)), problems);
        assertTrue(problems.isEmpty(), problems.toString());
        assertSame(config, type.get(attachment));
        assertEquals(9, config.size);
        assertEquals("default", config.name);
        assertTrue(config.isFixed());
        assertTrue(config.isAttached());
        assertEquals(1, config.attaches);
    }

    @Test
    void emptyOrNullGivesDefaults() {
        Config empty = modules.fixed(new TestAttachment(attachmentType), type, DataNode.object(), new ArrayList<>());
        Config none = modules.fixed(new TestAttachment(attachmentType), type, null, new ArrayList<>());
        assertEquals(3, empty.size);
        assertEquals(3, none.size);
    }

    @Test
    void badFieldIsReportedAndKeepsDefault() {
        List<String> problems = new ArrayList<>();
        Config config = modules.fixed(new TestAttachment(attachmentType), type, DataNode.object().put("size", DataNode.of("big")), problems);
        assertEquals(3, config.size);
        assertFalse(problems.isEmpty());
    }

    @Test
    void codeConfiguresBeforeAttach() {
        Config config = modules.fixed(new TestAttachment(attachmentType), type, module -> {
            assertEquals(0, module.attaches);
            module.size = 12;
        });
        assertEquals(12, config.size);
        assertEquals(1, config.attaches);
    }

    @Test
    void attachesAModuleMadeInCode() {
        Config made = new Config();
        made.size = 7;
        TestAttachment attachment = new TestAttachment(attachmentType);
        assertSame(made, modules.fixedInstance(attachment, type, made));
        assertSame(made, type.get(attachment));
        assertTrue(made.isFixed());
        assertEquals(1, made.attaches);
        assertThrows(IllegalArgumentException.class, () -> modules.fixedInstance(new TestAttachment(attachmentType), type, made));
    }

    @Test
    void needsNoSubscriptionAndIsNotTracked() {
        assertFalse(type.isEnabled());
        modules.fixed(new TestAttachment(attachmentType), type, module -> {
        });
        assertEquals(0, modules.count(Side.SERVER, type));
        assertEquals(0, modules.count(Side.CLIENT, type));
    }

    @Test
    void cannotBeMarkedDirty() {
        Config config = modules.fixed(new TestAttachment(attachmentType), type, module -> {
        });
        assertThrows(IllegalStateException.class, config::markDirty);
        assertThrows(IllegalStateException.class, () -> config.markDirty("size"));
    }

    @Test
    void onlyOncePerAttachment() {
        TestAttachment attachment = new TestAttachment(attachmentType);
        modules.fixed(attachment, type, module -> {
        });
        assertThrows(IllegalStateException.class, () -> modules.fixed(attachment, type, module -> {
        }));
    }
}
