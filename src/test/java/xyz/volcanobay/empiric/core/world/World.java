package xyz.volcanobay.empiric.core.world;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import xyz.volcanobay.empiric.core.EmpiricEngine;
import xyz.volcanobay.empiric.core.module.Side;
import xyz.volcanobay.empiric.core.system.SystemScheduler;

import java.util.*;
import java.util.function.Consumer;

/**
 * The entities of one engine on one side. Get it from {@link EmpiricEngine#world(Side)}. Spawning and destroying
 * must happen on the main thread, so systems on worker threads go through their command buffer.
 */
public final class World {

    private final EmpiricEngine engine;
    private final Side side;
    private final IntArrayList free = new IntArrayList();
    private final List<Consumer<Entity>> destroyListeners = new ArrayList<>();
    private final List<Consumer<Entity>> destroyedListeners = new ArrayList<>();
    private final Set<Entity> destroying = new HashSet<>();
    private Entity[] entities = new Entity[16];
    private int[] generations = new int[16];
    private int used;
    private int size;

    public World(EmpiricEngine engine, Side side) {
        this.engine = engine;
        this.side = side;
    }

    public EmpiricEngine engine() {
        return engine;
    }

    public Side side() {
        return side;
    }

    public Entity spawn() {
        SystemScheduler.guardStructural();
        int index;
        if (free.isEmpty()) {
            index = used++;
            if (index == entities.length) {
                entities = Arrays.copyOf(entities, index * 2);
                generations = Arrays.copyOf(generations, index * 2);
            }
        } else {
            index = free.popInt();
        }
        Entity entity = new Entity(this, ((long) generations[index] << 32) | (index & 0xFFFFFFFFL));
        entities[index] = entity;
        size++;
        return entity;
    }

    /**
     * Calls the listener just before a live entity of this world is destroyed, while its modules are still attached.
     *
     * @return a handle that removes the listener when run
     */
    public Runnable onDestroy(Consumer<Entity> listener) {
        destroyListeners.add(listener);
        return () -> destroyListeners.remove(listener);
    }

    /**
     * Calls the listener just after a live entity of this world was destroyed, once its modules are detached.
     *
     * @return a handle that removes the listener when run
     */
    public Runnable onDestroyed(Consumer<Entity> listener) {
        destroyedListeners.add(listener);
        return () -> destroyedListeners.remove(listener);
    }

    /**
     * The live entity with this id, or null if it is dead or the id is stale.
     */
    public Entity get(long id) {
        int index = (int) id;
        if (index < 0 || index >= used) {
            return null;
        }
        Entity entity = entities[index];
        return entity != null && generations[index] == (int) (id >>> 32) ? entity : null;
    }

    public boolean isAlive(long id) {
        return get(id) != null;
    }

    public int size() {
        return size;
    }

    /**
     * Calls the action for every live entity. Entities spawned during the loop may or may not be visited.
     */
    public void forEach(Consumer<Entity> action) {
        for (int i = 0; i < used; i++) {
            Entity entity = entities[i];
            if (entity != null) {
                action.accept(entity);
            }
        }
    }

    void destroy(Entity entity) {
        SystemScheduler.guardStructural();
        int index = (int) entity.id();
        if (entities[index] != entity || !destroying.add(entity)) {
            return;
        }
        for (Consumer<Entity> listener : destroyListeners) {
            listener.accept(entity);
        }
        engine.modules().detachAll(entity);
        for (Consumer<Entity> listener : destroyedListeners) {
            listener.accept(entity);
        }
        destroying.remove(entity);
        entities[index] = null;
        generations[index]++;
        free.add(index);
        size--;
    }
}
