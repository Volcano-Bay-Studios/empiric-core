package xyz.volcanobay.empiric.core.system;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.module.*;
import xyz.volcanobay.empiric.core.module.Module;
import xyz.volcanobay.empiric.core.world.Entity;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class QueryTest {

    private static Set<Entity> brute(List<Entity> entities, List<ModuleType<?, Entity>> required, List<ModuleType<?, Entity>> without) {
        Set<Entity> found = new HashSet<>();
        for (Entity entity : entities) {
            boolean matches = true;
            for (ModuleType<?, Entity> type : required) {
                matches &= entity.has(type);
            }
            for (ModuleType<?, Entity> type : without) {
                matches &= !entity.has(type);
            }
            if (matches) {
                found.add(entity);
            }
        }
        return found;
    }

    private static void check(Query query, Set<Entity> expected, int width) {
        QueryIndex index = query.index(Side.SERVER);
        assertEquals(expected.size(), index.size());
        Set<Entity> seen = new HashSet<>();
        for (int i = 0; i < index.size(); i++) {
            Module<?>[] tuple = index.tuples()[i];
            assertEquals(width, tuple.length);
            for (int m = 0; m < width; m++) {
                assertSame(tuple[0].attachment(), tuple[m].attachment());
                assertTrue(tuple[m].isAttached());
            }
            seen.add((Entity) tuple[0].attachment());
        }
        assertEquals(expected, seen);
    }

    @Test
    void queriesMatchABruteForceRecountUnderChurn() {
        Env env = new Env().start();
        List<ModuleType<?, Entity>> chances = List.of(env.pos, env.vel, env.mark);
        Query early = env.engine.modules().query(List.of(env.pos, env.vel), List.of(env.mark));
        Query single = env.engine.modules().query(List.of(env.pos), List.of());
        List<Entity> entities = new ArrayList<>();
        for (int i = 0; i < 1000; i++) {
            entities.add(env.spawn());
        }
        Random random = new Random(42);
        Query late = null;
        for (int round = 0; round < 30; round++) {
            for (int op = 0; op < 400; op++) {
                Entity entity = entities.get(random.nextInt(entities.size()));
                ModuleType<?, Entity> type = chances.get(random.nextInt(chances.size()));
                int what = random.nextInt(10);
                if (what < 5) {
                    type.attach(entity);
                } else if (what < 9) {
                    entity.detach(type);
                } else {
                    entity.destroy();
                    entities.remove(entity);
                    entities.add(env.spawn());
                }
            }
            if (round == 10) {
                late = env.engine.modules().query(List.of(env.pos, env.vel), List.of(env.mark));
                assertSame(early, late);
                late = env.engine.modules().query(List.of(env.vel, env.pos), List.of());
            }
            check(early, brute(entities, List.of(env.pos, env.vel), List.of(env.mark)), 2);
            check(single, brute(entities, List.of(env.pos), List.of()), 1);
            if (late != null) {
                check(late, brute(entities, List.of(env.vel, env.pos), List.of()), 2);
            }
        }
    }

    @Test
    void tuplesListModulesInParameterOrderAndViewsWork() {
        Env env = new Env().start();
        Entity entity = env.spawn();
        env.pos.attach(entity);
        env.vel.attach(entity);
        QueryView view = env.engine.systems().query(Side.SERVER, Env.Vel.class, Env.Pos.class);
        assertEquals(1, view.size());
        view.forEach(tuple -> {
            assertSame(entity.get(env.vel), tuple[0]);
            assertSame(entity.get(env.pos), tuple[1]);
        });
        entity.destroy();
        assertEquals(0, view.size());
    }
}
