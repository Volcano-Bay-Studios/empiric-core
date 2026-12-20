package xyz.volcanobay.empiric.core.system;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.module.Side;
import xyz.volcanobay.empiric.core.system.Env.Pos;
import xyz.volcanobay.empiric.core.world.Entity;

import static org.junit.jupiter.api.Assertions.*;

class PinningTest {

    public static class Plain {
    }

    @ThreadSafe
    public static class Safe {
    }

    public static class Registered {
    }

    public enum Mode {
        A
    }

    public record Settings(int count, String name, Mode mode) {
    }

    public record Nested(Settings settings, double amount) {
    }

    public record Unsafe(Plain plain) {
    }

    @EmpiricSystem
    public static class TakesEntity {

        @Execute
        public void run(Pos pos, Entity entity) {
        }
    }

    @EmpiricSystem
    @ParallelSafe
    public static class TakesEntitySafely {

        @Execute
        public void run(Pos pos, Entity entity) {
        }
    }

    @EmpiricSystem
    public static class TakesPlain {

        @Execute
        public void run(Pos pos, @Resource Plain plain) {
        }
    }

    @EmpiricSystem
    public static class TakesSettings {

        @Execute
        public void run(Pos pos, @Resource Settings settings, @Resource Safe safe, @Resource Registered registered) {
        }
    }

    @EmpiricSystem
    public static class TakesPlainSafely {

        @Execute
        @ParallelSafe
        public void run(Pos pos, @Resource Plain plain) {
        }
    }

    private static UnitInfo only(Env env) {
        return env.engine.systems().describe(Side.SERVER).get(0);
    }

    private static Env with(Object system) {
        Env env = new Env().add(system);
        env.engine.systems().resources().put(Side.SERVER, Plain.class, new Plain());
        env.engine.systems().resources().put(Side.SERVER, Settings.class, new Settings(1, "a", Mode.A));
        env.engine.systems().resources().put(Side.SERVER, Safe.class, new Safe());
        env.engine.systems().resources().put(Side.SERVER, Registered.class, new Registered());
        return env;
    }

    @Test
    void aPinnedTypePinsTheUnitWithAReason() {
        Env env = with(new TakesEntity());
        env.engine.systems().pin(Entity.class);
        env.start();
        UnitInfo info = only(env);
        assertFalse(info.parallel());
        assertEquals(1, info.pinReasons().size());
        assertTrue(info.pinReasons().get(0).contains("Entity"));
    }

    @Test
    void withoutPinnedTypesTheUnitIsParallel() {
        Env env = with(new TakesEntity()).start();
        assertTrue(only(env).parallel());
        assertTrue(only(env).pinReasons().isEmpty());
    }

    @Test
    void parallelSafeUnpins() {
        Env env = with(new TakesEntitySafely());
        env.engine.systems().pin(Entity.class);
        env.start();
        assertTrue(only(env).parallel());
    }

    @Test
    void aResourceThatIsNotThreadSafePins() {
        Env env = with(new TakesPlain()).start();
        UnitInfo info = only(env);
        assertFalse(info.parallel());
        assertTrue(info.pinReasons().get(0).contains("Plain"));
    }

    @Test
    void recordsOfPrimitivesAndAnnotatedAndRegisteredTypesDontPin() {
        Env env = with(new TakesSettings());
        env.engine.systems().resources().threadSafe(Registered.class);
        env.start();
        assertTrue(only(env).parallel());
        Resources resources = env.engine.systems().resources();
        assertTrue(resources.isThreadSafe(Nested.class));
        assertFalse(resources.isThreadSafe(Unsafe.class));
        assertFalse(resources.isThreadSafe(Plain.class));
    }

    @Test
    void parallelSafeUnpinsAResource() {
        Env env = with(new TakesPlainSafely()).start();
        assertTrue(only(env).parallel());
    }
}
