package xyz.volcanobay.empiric.core.system;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.data.Data;
import xyz.volcanobay.empiric.core.module.Module;
import xyz.volcanobay.empiric.core.module.ModuleType;
import xyz.volcanobay.empiric.core.module.Side;
import xyz.volcanobay.empiric.core.world.Entity;
import xyz.volcanobay.empiric.core.world.Worlds;

import java.util.List;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

class SharedParameterTest {

    public interface Charged {

        void charge(double amount);
    }

    public interface Unused {
    }

    public static final class Cell extends Module<Entity> implements Charged {

        @Data
        public double charge;

        @Override
        public void charge(double amount) {
            charge += amount;
        }
    }

    public static final class Capacitor extends Module<Entity> implements Charged {

        @Data
        public double charge;

        @Override
        public void charge(double amount) {
            charge += amount * 2;
        }
    }

    @EmpiricSystem
    public static class Charger {

        @Execute
        public void run(Charged charged, @DeltaTime double dt) {
            charged.charge(1);
        }
    }

    @EmpiricSystem
    public static class Nobody {

        @Execute
        public void run(Unused unused) {
        }
    }

    @EmpiricSystem
    public static class Mixed {

        @Execute
        public void run(Charged charged, Env.Pos pos) {
        }
    }

    @EmpiricSystem
    public static class Twice {

        @Execute
        public void run(Charged first, Unused second) {
        }
    }

    private static final class Setup {

        final Env env = new Env();
        final ModuleType<Cell, Entity> cell = register("test:cell", Cell.class, Cell::new);
        final ModuleType<Capacitor, Entity> capacitor = register("test:capacitor", Capacitor.class, Capacitor::new);

        private <M extends Module<Entity>> ModuleType<M, Entity> register(String id, Class<M> moduleClass, Supplier<M> factory) {
            ModuleType<M, Entity> type = ModuleType.builder(() -> id, moduleClass, Worlds.entities(env.engine), factory).build();
            env.engine.modules().register(type);
            return type;
        }

        Setup start() {
            env.start();
            env.engine.modules().subscribe("test", cell);
            env.engine.modules().subscribe("test", capacitor);
            return this;
        }
    }

    @Test
    void anInterfaceRunsOncePerImplementingType() {
        Setup setup = new Setup();
        setup.env.add(new Charger());
        setup.start();
        Entity first = setup.env.spawn();
        Entity second = setup.env.spawn();
        Cell cell = setup.env.engine.modules().attach(first, setup.cell);
        Capacitor capacitor = setup.env.engine.modules().attach(second, setup.capacitor);
        Cell both = setup.env.engine.modules().attach(second, setup.cell);
        setup.env.run();
        setup.env.run();
        assertEquals(2, cell.charge);
        assertEquals(2, both.charge);
        assertEquals(4, capacitor.charge);
        List<UnitInfo> units = setup.env.engine.systems().describe(Side.SERVER);
        assertEquals(2, units.size());
        assertTrue(units.stream().anyMatch(unit -> unit.id().equals("charger#run[test:cell]")));
        assertTrue(units.stream().anyMatch(unit -> unit.id().equals("charger#run[test:capacitor]")));
    }

    @Test
    void anInterfaceNoTypeImplementsMakesNoUnits() {
        Setup setup = new Setup();
        setup.env.add(new Nobody());
        setup.start();
        setup.env.run();
        assertEquals(0, setup.env.engine.systems().describe(Side.SERVER).size());
    }

    @Test
    void anInterfaceNextToAnotherModuleThrows() {
        Setup setup = new Setup();
        setup.env.add(new Mixed());
        assertThrows(IllegalStateException.class, () -> {
            setup.start();
            setup.env.engine.systems().build();
        });
    }

    @Test
    void twoInterfacesThrow() {
        Setup setup = new Setup();
        setup.env.add(new Twice());
        assertThrows(IllegalStateException.class, () -> {
            setup.start();
            setup.env.engine.systems().build();
        });
    }
}
