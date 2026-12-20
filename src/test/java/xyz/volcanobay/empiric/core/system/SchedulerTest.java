package xyz.volcanobay.empiric.core.system;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.module.Side;
import xyz.volcanobay.empiric.core.system.Env.*;
import xyz.volcanobay.empiric.core.world.Entity;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class SchedulerTest {

    @EmpiricSystem
    public static class WriteX {

        @Execute
        public void run(Pos pos) {
            pos.x += 1;
        }
    }

    @EmpiricSystem
    public static class ReadX {

        @Execute
        public void run(@Read Pos pos) {
        }
    }

    @EmpiricSystem
    public static class WriteY {

        @Execute
        public void run(Vel vel) {
            vel.dx += 1;
        }
    }

    @EmpiricSystem(after = "write_y")
    public static class Later {

        @Execute
        public void run(Tag tag) {
        }
    }

    @EmpiricSystem(before = "cycle_b")
    public static class CycleA {

        @Execute
        public void run(Tag tag) {
        }
    }

    @EmpiricSystem(before = "cycle_a")
    public static class CycleB {

        @Execute
        public void run(Mark mark) {
        }
    }

    @EmpiricSystem
    public static class Skipping {

        public final AtomicInteger runs = new AtomicInteger();

        @Execute
        @Without(Mark.class)
        public void run(Pos pos) {
            runs.incrementAndGet();
        }
    }

    @EmpiricSystem
    public static class Once {

        public int runs;
        public double lastDelta;

        @Execute
        public void run(@DeltaTime double delta) {
            runs++;
            lastDelta = delta;
        }
    }

    @EmpiricSystem
    public static class BadParameter {

        @Execute
        public void run(Pos pos, String text) {
        }
    }

    @EmpiricSystem
    public static class AttachmentOnly {

        @Execute
        public void run(Entity entity) {
        }
    }

    private static UnitInfo info(Env env, String id) {
        for (UnitInfo info : env.engine.systems().describe(Side.SERVER)) {
            if (info.id().equals(id)) {
                return info;
            }
        }
        throw new AssertionError("no unit " + id);
    }

    @Test
    void conflictsDecideTheWaves() {
        Env env = new Env().add(new WriteX()).add(new ReadX()).add(new WriteY()).start();
        assertEquals(0, info(env, "write_x#run").wave());
        assertEquals(1, info(env, "read_x#run").wave());
        assertEquals(0, info(env, "write_y#run").wave());
        assertEquals(List.of("test:pos"), info(env, "write_x#run").writes());
        assertEquals(List.of("test:pos"), info(env, "read_x#run").reads());
        assertTrue(info(env, "write_x#run").parallel());
    }

    @Test
    void explicitOrderPushesAUnitLater() {
        Env env = new Env().add(new Later()).add(new WriteY()).start();
        assertEquals(1, info(env, "later#run").wave());
        assertEquals(0, info(env, "write_y#run").wave());
    }

    @Test
    void cyclesAreErrors() {
        Env env = new Env().add(new CycleA()).add(new CycleB());
        IllegalStateException error = assertThrows(IllegalStateException.class, env::start);
        assertTrue(error.getMessage().contains("cycle"), error.getMessage());
        assertTrue(error.getMessage().contains("cycle_a") && error.getMessage().contains("cycle_b"), error.getMessage());
    }

    @Test
    void badParametersNameTheMethodAndParameter() {
        IllegalStateException error = assertThrows(IllegalStateException.class, () -> new Env().add(new BadParameter()).start());
        assertTrue(error.getMessage().contains("bad_parameter#run parameter 1"), error.getMessage());
    }

    @Test
    void anAttachmentWithoutModulesIsRejected() {
        assertThrows(IllegalStateException.class, () -> new Env().add(new AttachmentOnly()).start());
    }

    @Test
    void withoutSkipsAndMethodsWithoutModulesRunOnce() {
        Skipping skipping = new Skipping();
        Once once = new Once();
        Env env = new Env().add(skipping).add(once).start();
        for (int i = 0; i < 4; i++) {
            Entity entity = env.spawn();
            env.pos.attach(entity);
            if (i % 2 == 0) {
                env.mark.attach(entity);
            }
        }
        env.run();
        assertEquals(2, skipping.runs.get());
        assertEquals(1, once.runs);
        assertEquals(0.05, once.lastDelta);
        env.run();
        assertEquals(4, skipping.runs.get());
        assertEquals(2, once.runs);
        UnitInfo unit = info(env, "skipping#run");
        assertEquals(2, unit.querySize());
        assertTrue(unit.lastNanos() >= 0);
    }

    @Test
    void systemsCantBeAddedAfterBuild() {
        Env env = new Env().start();
        assertTrue(env.engine.systems().isBuilt());
        assertThrows(IllegalStateException.class, () -> env.engine.systems().add(new WriteX()));
        assertFalse(env.engine.systems().describe(Side.SERVER).iterator().hasNext());
        assertEquals(new ArrayList<>(), env.engine.systems().describe(Side.CLIENT));
    }

    @EmpiricSystem
    public static class Counting {

        public int mutations;

        @OnMutate({"energy"})
        public void changed(Battery battery) {
            mutations++;
        }
    }

    @Test
    void onMutateFiresOnceAfterAFieldWriteAndAFlush() {
        Counting counting = new Counting();
        Env env = new Env().add(counting).start();
        Entity entity = env.spawn();
        Battery battery = env.battery.attach(entity);
        env.engine.modules().flushDirty(Side.SERVER, (module, dirty) -> {
        });
        assertEquals(0, counting.mutations);
        battery.other = 4;
        env.engine.modules().flushDirty(Side.SERVER, (module, dirty) -> {
        });
        assertEquals(0, counting.mutations);
        battery.energy = 7;
        env.engine.modules().flushDirty(Side.SERVER, (module, dirty) -> {
        });
        assertEquals(1, counting.mutations);
        env.engine.modules().flushDirty(Side.SERVER, (module, dirty) -> {
        });
        assertEquals(1, counting.mutations);
    }
}
