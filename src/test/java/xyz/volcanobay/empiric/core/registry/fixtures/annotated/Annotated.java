package xyz.volcanobay.empiric.core.registry.fixtures.annotated;

import xyz.volcanobay.empiric.core.EmpiricEngineTest.TestAttachment;
import xyz.volcanobay.empiric.core.attachment.AttachmentType;
import xyz.volcanobay.empiric.core.data.*;
import xyz.volcanobay.empiric.core.data.spec.SimpleSpec;
import xyz.volcanobay.empiric.core.entry.DataEntryType;
import xyz.volcanobay.empiric.core.module.*;
import xyz.volcanobay.empiric.core.module.Module;
import xyz.volcanobay.empiric.core.registry.Ref;
import xyz.volcanobay.empiric.core.registry.Register;
import xyz.volcanobay.empiric.core.ui.Widget;
import xyz.volcanobay.empiric.core.ui.blueprint.Blueprints;
import xyz.volcanobay.empiric.core.ui.blueprint.WidgetType;
import xyz.volcanobay.empiric.core.ui.graph.GraphPalette;

public final class Annotated {

    private Annotated() {
    }

    public static final class Point {

        public int x;
        public int y;

        public Point(int x, int y) {
            this.x = x;
            this.y = y;
        }
    }

    public record Tag(String name) {

    }

    public interface Shape {
    }

    @Register(value = "circle", registry = "empiric-core:polymorphic")
    @SelfSpec
    public static final class Circle implements Shape {

        @Data
        public int radius;
    }

    public static final class Config {

        @Data
        public int size = 1;
    }

    public static final class HolderType extends AttachmentType<TestAttachment, Object> {

        public HolderType() {
            super("annotated:holder");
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

    @Register
    public interface Pulse extends Behavior {

        Ref<BehaviorKey<Pulse>> KEY = Ref.create();
    }

    public interface Tock extends Behavior {
    }

    public static final class PulseModule extends Module<TestAttachment> implements Pulse, Tock {

        @Data
        public Point point = new Point(0, 0);
    }

    @Register
    public static final Spec<Point> POINT_SPEC = SimpleSpec.of((buffer, point) -> {
        buffer.putInt(point.x);
        buffer.putInt(point.y);
    }, buffer -> new Point(buffer.takeInt(), buffer.takeInt()));

    @Register("tag_factory")
    public static final SpecFactory TAG_FACTORY = (type, raw, resolution, registry) -> raw == Tag.class ? SimpleSpec.of((buffer, tag) -> buffer.putString(tag.name), buffer -> new Tag(buffer.takeString())) : null;

    @Register
    public static final DataEntryType<Config> CONFIG = new DataEntryType<>("annotated:config", Config.class, Config::new);

    @Register
    public static final HolderType HOLDER = new HolderType();

    @Register("tock")
    public static final Ref<BehaviorKey<Tock>> TOCK = Ref.create();

    @Register("pulse_module")
    public static final ModuleType<PulseModule, TestAttachment> MODULE = ModuleType.builder(PulseModule.class, HOLDER, PulseModule::new).build();

    @Register
    public static final WidgetType<Widget> WIDGET = WidgetType.of("annotated_widget", props -> new Widget());

    @Register("annotated_palette")
    public static final Ref<GraphPalette> PALETTE = Ref.create();

    @Register("annotated_action")
    public static final Blueprints.ActionType ACTION = (widget, action, context) -> () -> {
    };
}
