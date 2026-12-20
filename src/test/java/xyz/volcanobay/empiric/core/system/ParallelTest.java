package xyz.volcanobay.empiric.core.system;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.module.ModuleType;
import xyz.volcanobay.empiric.core.module.Side;
import xyz.volcanobay.empiric.core.system.Env.Pos;
import xyz.volcanobay.empiric.core.system.Env.Vel;
import xyz.volcanobay.empiric.core.world.Entity;
import xyz.volcanobay.empiric.core.world.Worlds;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class ParallelTest {

    @EmpiricSystem
    public static class Reaper {

        @Execute
        public void run(Pos pos, Entity entity, CommandBuffer buffer) {
            if (((int) entity.id() & 1) == 0) {
                buffer.run(entity::destroy);
            }
        }
    }

    @EmpiricSystem
    public static class DirectDetacher {

        private final ModuleType<Pos, Entity> pos;

        public DirectDetacher(ModuleType<Pos, Entity> pos) {
            this.pos = pos;
        }

        @Execute
        public void run(Pos component, Entity entity) {
            pos.detach(entity);
        }
    }

    @EmpiricSystem
    public static class PinnedDetacher {

        private final ModuleType<Pos, Entity> pos;

        public PinnedDetacher(ModuleType<Pos, Entity> pos) {
            this.pos = pos;
        }

        @Execute
        @MainThread
        public void run(Pos component, Entity entity) {
            pos.detach(entity);
        }
    }

    @EmpiricSystem
    public static class ReadMarker {

        @Execute
        public void run(@Read Pos pos) {
            pos.markDirty();
        }
    }

    @EmpiricSystem
    public static class Integrate {

        @Execute
        public void run(Pos pos, @Read Vel vel, @DeltaTime double delta) {
            pos.x += vel.dx * delta;
            pos.y += vel.dy * delta;
        }
    }

    @EmpiricSystem
    public static class Logger {

        public final List<Integer> log = new ArrayList<>();

        @Execute
        public void run(@Read Pos pos, Entity entity, CommandBuffer buffer) {
            int id = (int) entity.id();
            buffer.run(() -> log.add(id));
        }
    }

    private static Env spawn(Env env, int count) {
        for (int i = 0; i < count; i++) {
            env.pos.attach(env.spawn());
        }
        return env;
    }

    @Test
    void parallelDestroyThroughTheBufferKeepsOddEntities() {
        Env env = new Env().add(new Reaper());
        env.engine.systems().executor(new ForkJoinExecutor());
        env.engine.systems().batchSize(64);
        env.engine.devMode(true);
        env.start();
        spawn(env, 10_000);
        env.run();
        assertEquals(5000, Worlds.of(env.engine, Side.SERVER).size());
        assertEquals(5000, env.engine.systems().query(Side.SERVER, Pos.class).size());
        Worlds.of(env.engine, Side.SERVER).forEach(entity -> assertEquals(1, (int) entity.id() & 1));
    }

    @Test
    void directDetachInAParallelUnitThrowsInDevMode() {
        for (SystemExecutor executor : List.of(new ForkJoinExecutor(), new SequentialExecutor())) {
            Env env = new Env();
            env.add(new DirectDetacher(env.pos));
            env.engine.devMode(true);
            env.engine.systems().executor(executor);
            env.start();
            spawn(env, 3);
            IllegalStateException error = assertThrows(IllegalStateException.class, env::run);
            assertTrue(error.getMessage().contains("directly during a parallel wave"), error.getMessage());
            assertTrue(error.getMessage().contains("direct_detacher#run"), error.getMessage());
            assertEquals(3, env.engine.systems().query(Side.SERVER, Pos.class).size());
        }
    }

    @Test
    void directDetachIsFineOnAPinnedUnit() {
        Env env = new Env();
        env.add(new PinnedDetacher(env.pos));
        env.engine.devMode(true);
        env.start();
        spawn(env, 50);
        env.run();
        assertEquals(0, env.engine.systems().query(Side.SERVER, Pos.class).size());
    }

    @Test
    void markingAReadModuleInAParallelUnitThrowsOutsideDevModeToo() {
        Env env = new Env().add(new ReadMarker()).start();
        spawn(env, 5);
        IllegalStateException error = assertThrows(IllegalStateException.class, env::run);
        assertTrue(error.getMessage().contains("test:pos"), error.getMessage());
    }

    private static double[] simulate(SystemExecutor executor) {
        Env env = new Env().add(new Integrate());
        env.engine.systems().executor(executor);
        env.engine.systems().batchSize(100);
        env.start();
        Random random = new Random(7);
        List<Entity> entities = new ArrayList<>();
        for (int i = 0; i < 10_000; i++) {
            Entity entity = env.spawn();
            env.pos.attach(entity);
            Vel vel = env.vel.attach(entity);
            vel.dx = random.nextDouble() - 0.5;
            vel.dy = random.nextDouble() - 0.5;
            entities.add(entity);
        }
        for (int step = 0; step < 100; step++) {
            env.run();
        }
        double[] result = new double[entities.size() * 2];
        for (int i = 0; i < entities.size(); i++) {
            result[i * 2] = entities.get(i).get(env.pos).x;
            result[i * 2 + 1] = entities.get(i).get(env.pos).y;
        }
        return result;
    }

    @Test
    void forkJoinAndSequentialGiveTheSameResults() {
        double[] parallel = simulate(new ForkJoinExecutor());
        double[] sequential = simulate(new SequentialExecutor());
        assertArrayEquals(sequential, parallel, 0);
        assertTrue(parallel[0] != 0 || parallel[1] != 0);
    }

    private static List<Integer> logged(SystemExecutor executor) {
        Logger logger = new Logger();
        Env env = new Env().add(logger);
        env.engine.systems().executor(executor);
        env.engine.systems().batchSize(33);
        env.start();
        spawn(env, 5000);
        env.run();
        env.run();
        return logger.log;
    }

    @Test
    void commandBufferOrderIsTheSameForEveryExecutor() {
        List<Integer> parallel = logged(new ForkJoinExecutor());
        List<Integer> sequential = logged(new SequentialExecutor());
        assertEquals(10_000, parallel.size());
        assertEquals(sequential, parallel);
    }
}
