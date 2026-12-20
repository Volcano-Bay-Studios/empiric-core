package xyz.volcanobay.empiric.core.world;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.module.Side;
import xyz.volcanobay.empiric.core.system.Env;

import static org.junit.jupiter.api.Assertions.*;

class ReentrantDestroyTest {

    @Test
    void destroyFromListenerIsIgnored() {
        Env env = new Env().start();
        World world = Worlds.of(env.engine, Side.SERVER);
        world.onDestroy((Entity entity) -> entity.destroy());
        world.onDestroyed((Entity entity) -> entity.destroy());
        Entity doomed = world.spawn();
        Entity other = world.spawn();
        doomed.destroy();
        assertFalse(doomed.isAlive());
        assertEquals(1, world.size());
        Entity first = world.spawn();
        Entity second = world.spawn();
        assertNotEquals(first.id(), second.id());
        assertNotEquals(other.id(), first.id());
        assertNotEquals(other.id(), second.id());
        assertEquals(3, world.size());
    }
}
