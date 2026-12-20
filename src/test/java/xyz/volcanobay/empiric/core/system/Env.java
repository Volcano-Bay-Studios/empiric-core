package xyz.volcanobay.empiric.core.system;

import xyz.volcanobay.empiric.core.EmpiricEngine;
import xyz.volcanobay.empiric.core.data.Data;
import xyz.volcanobay.empiric.core.module.Module;
import xyz.volcanobay.empiric.core.module.ModuleType;
import xyz.volcanobay.empiric.core.module.Side;
import xyz.volcanobay.empiric.core.module.SyncBehavior;
import xyz.volcanobay.empiric.core.world.Entity;
import xyz.volcanobay.empiric.core.world.Worlds;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

public final class Env {

    public static final class Pos extends Module<Entity> {

        @Data
        public double x;
        @Data
        public double y;
    }

    public static final class Vel extends Module<Entity> {

        @Data
        public double dx;
        @Data
        public double dy;
    }

    public static final class Tag extends Module<Entity> {
    }

    public static final class Mark extends Module<Entity> {
    }

    public static final class Battery extends Module<Entity> implements SyncBehavior {

        @Data
        public int energy;
        @Data
        public int other;
    }

    public final EmpiricEngine engine = new EmpiricEngine();
    public final ModuleType<Pos, Entity> pos = type("test:pos", Pos.class, Pos::new);
    public final ModuleType<Vel, Entity> vel = type("test:vel", Vel.class, Vel::new);
    public final ModuleType<Tag, Entity> tag = type("test:tag", Tag.class, Tag::new);
    public final ModuleType<Mark, Entity> mark = type("test:mark", Mark.class, Mark::new);
    public final ModuleType<Battery, Entity> battery = type("test:battery", Battery.class, Battery::new);

    private final List<ModuleType<?, ?>> all = new ArrayList<>(List.of(pos, vel, tag, mark, battery));

    private <M extends Module<Entity>> ModuleType<M, Entity> type(String id, Class<M> moduleClass, Supplier<M> factory) {
        ModuleType<M, Entity> type = ModuleType.builder(() -> id, moduleClass, Worlds.entities(engine), factory).build();
        engine.modules().register(type);
        return type;
    }

    public Env start() {
        engine.bootstrap(List.of());
        for (ModuleType<?, ?> type : all) {
            engine.modules().subscribe("test", type);
        }
        return this;
    }

    public Env add(Object system) {
        engine.systems().add(system);
        return this;
    }

    public Entity spawn() {
        return Worlds.of(engine, Side.SERVER).spawn();
    }

    public void run() {
        engine.systems().run(Side.SERVER, SystemPhase.DEFAULT, 0.05);
    }
}
