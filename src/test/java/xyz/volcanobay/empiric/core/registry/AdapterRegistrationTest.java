package xyz.volcanobay.empiric.core.registry;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.EmpiricEngine;
import xyz.volcanobay.empiric.core.EmpiricEngineTest.TestAttachment;
import xyz.volcanobay.empiric.core.data.*;
import xyz.volcanobay.empiric.core.data.tree.DataNode;
import xyz.volcanobay.empiric.core.module.ModuleSystem;
import xyz.volcanobay.empiric.core.module.Side;
import xyz.volcanobay.empiric.core.plugin.EmpiricPlugin;
import xyz.volcanobay.empiric.core.registry.fixtures.annotated.Annotated;
import xyz.volcanobay.empiric.core.registry.fixtures.annotated.Annotated.*;
import xyz.volcanobay.empiric.core.registry.fixtures.annotateddup.DuplicateHolder;
import xyz.volcanobay.empiric.core.ui.blueprint.Blueprints;
import xyz.volcanobay.empiric.core.ui.blueprint.WidgetTypes;
import xyz.volcanobay.empiric.core.ui.graph.GraphPalette;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AdapterRegistrationTest {

    private static final List<String> PHASES = new ArrayList<>();
    private static EmpiricEngine engine;

    @AfterAll
    static void resetRefs() {
        TestRefs.reset();
    }

    @BeforeAll
    static void bootstrap() {
        engine = new EmpiricEngine();
        engine.scan(Annotated.class, "annotated");
        engine.bootstrap(List.of(new EmpiricPlugin() {
            @Override
            public void registerSpecs(xyz.volcanobay.empiric.core.data.SpecRegistry specs) {
                specs.polymorphic(Shape.class);
                PHASES.add("specs");
            }

            @Override
            public void registerData(xyz.volcanobay.empiric.core.entry.DataEntrySystem data) {
                PHASES.add("data specs=" + (engine.specs().spec(Point.class) != null) + " attachment=" + (engine.modules().attachmentType("annotated:holder") != null));
            }

            @Override
            public void registerAttachments(ModuleSystem modules) {
                PHASES.add("attachments data=" + (engine.data().type("annotated:config") != null) + " behaviors=" + modules.behaviors().size());
            }

            @Override
            public void registerBehaviors(ModuleSystem modules) {
                PHASES.add("behaviors attachment=" + (modules.attachmentType("annotated:holder") != null) + " modules=" + modules.types().size());
            }

            @Override
            public void registerModules(ModuleSystem modules) {
                PHASES.add("modules behaviors=" + modules.behaviors().size() + " types=" + modules.types().size());
            }
        }));
    }

    @Test
    void phasesRunInOrder() {
        assertEquals(List.of(
                "specs",
                "data specs=true attachment=false",
                "attachments data=true behaviors=0",
                "behaviors attachment=true modules=0",
                "modules behaviors=" + engine.modules().behaviors().size() + " types=0"), PHASES);
        assertEquals(2, engine.modules().behaviors().size());
        assertEquals(1, engine.modules().types().size());
    }

    @Test
    void specRoundTrips() {
        Spec<Point> spec = engine.specs().spec(Point.class);
        DataContext context = engine.specs().context(Encoding.KEYED);
        DataBuffer buffer = new ByteArrayDataBuffer();
        spec.write(buffer, new Point(3, 4), context);
        Point read = spec.read(buffer, context);
        assertEquals(3, read.x);
        assertEquals(4, read.y);
    }

    @Test
    void specFactoryRoundTrips() {
        Spec<Tag> spec = engine.specs().spec(Tag.class);
        DataContext context = engine.specs().context(Encoding.KEYED);
        DataBuffer buffer = new ByteArrayDataBuffer();
        spec.write(buffer, new Tag("hi"), context);
        assertEquals("hi", spec.read(buffer, context).name());
    }

    @Test
    void polymorphicSubtypeRoundTrips() {
        Spec<Shape> spec = engine.specs().spec(Shape.class);
        DataContext context = engine.specs().context(Encoding.KEYED);
        Circle circle = new Circle();
        circle.radius = 7;
        DataBuffer buffer = new ByteArrayDataBuffer();
        spec.write(buffer, circle, context);
        Shape read = spec.read(buffer, context);
        assertEquals(7, ((Circle) read).radius);
    }

    @Test
    void dataEntryTypeLoads() {
        assertSame(Annotated.CONFIG, engine.data().type("annotated:config"));
        DataNode file = DataNode.object().put("size", DataNode.of(9L));
        assertEquals(9, Annotated.CONFIG.parse("annotated:a", file).value().size);
    }

    @Test
    void attachmentTypeHoldsModules() {
        assertSame(Annotated.HOLDER, engine.modules().attachmentType("annotated:holder"));
        TestAttachment attachment = new TestAttachment(Annotated.HOLDER);
        engine.modules().subscribe("annotated", Annotated.MODULE);
        assertNotNull(Annotated.MODULE.attach(attachment));
    }

    @Test
    void behaviorKeysIndexModules() {
        assertTrue(Annotated.Pulse.KEY.isBound());
        assertTrue(Annotated.TOCK.isBound());
        assertEquals("annotated:pulse", Annotated.Pulse.KEY.id());
        assertEquals("annotated:tock", Annotated.TOCK.id());
        assertTrue(Annotated.MODULE.has(Annotated.Pulse.KEY.get()));
        assertTrue(Annotated.MODULE.has(Annotated.TOCK.get()));
        assertEquals(Annotated.Pulse.class, Annotated.Pulse.KEY.get().type());
        TestAttachment attachment = new TestAttachment(Annotated.HOLDER);
        engine.modules().subscribe("annotated", Annotated.MODULE);
        PulseModule module = Annotated.MODULE.attach(attachment);
        int[] seen = {0};
        engine.modules().forEach(Side.SERVER, Annotated.Pulse.KEY.get(), pulse -> {
            if (pulse == module) {
                seen[0]++;
            }
        });
        assertEquals(1, seen[0]);
    }

    @Test
    void moduleFieldUsesAnnotatedSpec() {
        TestAttachment attachment = new TestAttachment(Annotated.HOLDER);
        engine.modules().subscribe("annotated", Annotated.MODULE);
        PulseModule module = Annotated.MODULE.attach(attachment);
        module.point = new Point(5, 6);
        DataBuffer buffer = new ByteArrayDataBuffer();
        engine.modules().save(attachment, buffer, engine.specs().context(Encoding.KEYED));
        TestAttachment loaded = new TestAttachment(Annotated.HOLDER);
        engine.modules().load(loaded, buffer, engine.specs().context(Encoding.KEYED));
        PulseModule copy = Annotated.MODULE.get(loaded);
        assertNotNull(copy);
        assertEquals(5, copy.point.x);
        assertEquals(6, copy.point.y);
    }

    @Test
    void widgetTypeIsFoundById() {
        assertSame(Annotated.WIDGET, engine.ui().widget("annotated_widget"));
    }

    @Test
    void paletteIsRegistered() {
        assertNotNull(engine.ui().palette("annotated:annotated_palette"));
        assertSame(engine.ui().palette("annotated:annotated_palette"), Annotated.PALETTE.get());
    }

    @Test
    void uiRegistriesStayInTheirEngine() {
        assertNull(WidgetTypes.get("annotated_widget"));
        assertNull(GraphPalette.get("annotated:annotated_palette"));
        assertFalse(Blueprints.hasAction("annotated_action"));
    }

    @Test
    void actionIsFoundByName() {
        assertNotNull(engine.ui().action("annotated_action"));
    }

    @Test
    void annotatedAndPluginRegistrationCollide() {
        EmpiricEngine other = new EmpiricEngine();
        other.scan(DuplicateHolder.class, "dup");
        assertThrows(IllegalStateException.class, () -> other.bootstrap(List.of(new EmpiricPlugin() {
            @Override
            public void registerAttachments(ModuleSystem modules) {
                modules.registerAttachment(new DuplicateHolder.DupType());
            }
        })));
    }
}
