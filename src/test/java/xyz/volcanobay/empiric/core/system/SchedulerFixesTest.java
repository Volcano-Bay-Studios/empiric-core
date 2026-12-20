package xyz.volcanobay.empiric.core.system;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.EmpiricEngine;
import xyz.volcanobay.empiric.core.module.Module;
import xyz.volcanobay.empiric.core.module.ModuleType;
import xyz.volcanobay.empiric.core.module.Requires;
import xyz.volcanobay.empiric.core.module.Side;
import xyz.volcanobay.empiric.core.world.Entity;
import xyz.volcanobay.empiric.core.world.Worlds;

import java.util.List;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

class SchedulerFixesTest {

    public static final class Heat extends Module<Entity> {
    }

    public static final class Motor extends Module<Entity> {

        @Requires
        Heat heat;
    }

    public static final class Tag extends Module<Entity> {
    }

    public static final class Mark extends Module<Entity> {
    }

    @EmpiricSystem
    public static class WriteHeat {

        @Execute
        public void run(Heat heat) {
        }
    }

    @EmpiricSystem
    public static class TakeMotor {

        @Execute
        public void run(Motor motor) {
        }
    }

    @EmpiricSystem
    public static class ReadMotor {

        @Execute
        public void run(@Read Motor motor) {
        }
    }

    @EmpiricSystem
    public static class ReadMotorToo {

        @Execute
        public void run(@Read Motor motor) {
        }
    }

    @EmpiricSystem
    public static class Boom {

        @Execute
        public void run(Heat heat) {
            throw new IllegalStateException("boom");
        }
    }

    @EmpiricSystem
    public static class Pinned {

        static boolean ran;

        @Execute
        @MainThread
        public void run(Tag tag) {
            ran = true;
        }
    }

    @EmpiricSystem
    public static class Buffered {

        static boolean applied;

        @Execute
        public void run(Mark mark, CommandBuffer buffer) {
            buffer.run(() -> applied = true);
        }
    }

    @EmpiricSystem
    public static class WatchesPlain {

        @OnMutate
        public void changed(Heat heat) {
        }
    }

    private final EmpiricEngine engine = new EmpiricEngine();
    private final ModuleType<Heat, Entity> heat = type("test:heat", Heat.class, Heat::new);
    private final ModuleType<Motor, Entity> motor = type("test:motor", Motor.class, Motor::new);
    private final ModuleType<Tag, Entity> tag = type("test:tag", Tag.class, Tag::new);
    private final ModuleType<Mark, Entity> mark = type("test:mark", Mark.class, Mark::new);

    private <M extends Module<Entity>> ModuleType<M, Entity> type(String id, Class<M> moduleClass, Supplier<M> factory) {
        ModuleType<M, Entity> type = ModuleType.builder(() -> id, moduleClass, Worlds.entities(engine), factory).build();
        engine.modules().register(type);
        return type;
    }

    private void start(Object... systems) {
        for (Object system : systems) {
            engine.systems().add(system);
        }
        engine.bootstrap(List.of());
        for (ModuleType<?, ?> type : List.of(heat, motor, tag, mark)) {
            engine.modules().subscribe("test", type);
        }
    }

    private int wave(String id) {
        for (UnitInfo info : engine.systems().describe(Side.SERVER)) {
            if (info.id().equals(id)) {
                return info.wave();
            }
        }
        throw new AssertionError("no unit " + id);
    }

    @Test
    void aRequiredModuleCountsAsWrittenThroughItsDependent() {
        start(new WriteHeat(), new TakeMotor());
        assertNotEquals(wave("write_heat#run"), wave("take_motor#run"));
    }

    @Test
    void aReadOnlyDependentOnlyReadsWhatItRequires() {
        start(new WriteHeat(), new ReadMotor(), new ReadMotorToo());
        assertNotEquals(wave("write_heat#run"), wave("read_motor#run"));
        assertEquals(wave("read_motor#run"), wave("read_motor_too#run"));
    }

    @Test
    void aFailingUnitStillLetsThePinnedUnitAndTheBuffersFinish() {
        start(new Boom(), new Pinned(), new Buffered());
        Entity entity = Worlds.of(engine, Side.SERVER).spawn();
        heat.attach(entity);
        tag.attach(entity);
        mark.attach(entity);
        Pinned.ran = false;
        Buffered.applied = false;
        assertThrows(IllegalStateException.class, () -> engine.systems().run(Side.SERVER, SystemPhase.DEFAULT, 0.05));
        assertTrue(Pinned.ran);
        assertTrue(Buffered.applied);
    }

    @Test
    void onMutateOnAnUnsyncedModuleIsRejected() {
        IllegalStateException error = assertThrows(IllegalStateException.class, () -> start(new WatchesPlain()));
        assertTrue(error.getMessage().contains("test:heat"));
    }
}
