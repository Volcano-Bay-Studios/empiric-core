package xyz.volcanobay.empiric.core.world;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.module.Side;
import xyz.volcanobay.empiric.core.system.Env;

import static org.junit.jupiter.api.Assertions.*;

class EntityTest {

    @Test
    void spawnAttachGetDestroy() {
        Env env = new Env().start();
        World world = Worlds.of(env.engine, Side.SERVER);
        Entity entity = world.spawn();
        assertEquals(1, world.size());
        assertTrue(entity.isAlive());
        assertSame(entity, world.get(entity.id()));
        assertSame(entity.world(), world);
        assertEquals(Side.SERVER, entity.side());
        assertSame(Worlds.entities(env.engine), entity.attachmentType());
        env.pos.attach(entity);
        assertNotNull(entity.get(env.pos));
        assertTrue(entity.has(env.pos));
        assertFalse(entity.has(env.vel));
        assertTrue(entity.detach(env.pos));
        assertFalse(entity.has(env.pos));
        entity.attach(env.vel);
        entity.destroy();
        assertFalse(entity.isAlive());
        assertEquals(0, world.size());
        assertNull(entity.get(env.vel));
        assertNull(world.get(entity.id()));
        entity.destroy();
        assertEquals(0, world.size());
    }

    @Test
    void reusedSlotsGetANewGeneration() {
        Env env = new Env().start();
        World world = Worlds.of(env.engine, Side.SERVER);
        Entity first = world.spawn();
        long oldId = first.id();
        first.destroy();
        Entity second = world.spawn();
        assertEquals((int) oldId, (int) second.id());
        assertNotEquals(oldId >>> 32, second.id() >>> 32);
        assertNull(world.get(oldId));
        assertFalse(first.isAlive());
        assertTrue(second.isAlive());
        assertSame(second, world.get(second.id()));
    }

    @Test
    void worldsAreLazyAndSeparate() {
        Env env = new Env().start();
        assertThrows(IllegalArgumentException.class, () -> Worlds.of(env.engine, Side.NONE));
        Entity server = Worlds.of(env.engine, Side.SERVER).spawn();
        assertEquals(0, Worlds.of(env.engine, Side.CLIENT).size());
        assertSame(server, Worlds.entities(env.engine).get(server.id()));
        int[] count = {0};
        Worlds.entities(env.engine).forEachLoaded(Side.SERVER, entity -> count[0]++);
        assertEquals(1, count[0]);
    }
}
