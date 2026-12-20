package xyz.volcanobay.empiric.core.world;

import xyz.volcanobay.empiric.core.attachment.Attachment;
import xyz.volcanobay.empiric.core.attachment.AttachmentType;
import xyz.volcanobay.empiric.core.module.Module;
import xyz.volcanobay.empiric.core.module.ModuleHolder;
import xyz.volcanobay.empiric.core.module.ModuleType;
import xyz.volcanobay.empiric.core.module.Side;

/**
 * A thing in a {@link World} that only exists as the modules attached to it. There is one handle object per live
 * entity. After {@link #destroy()} the handle stays around but {@link #isAlive()} is false.
 */
public final class Entity implements Attachment {

    private final World world;
    private final long id;
    private final ModuleHolder modules = new ModuleHolder(this);

    Entity(World world, long id) {
        this.world = world;
        this.id = id;
    }

    /**
     * The slot index in the low 32 bits and the generation of the slot in the high 32 bits.
     */
    public long id() {
        return id;
    }

    public World world() {
        return world;
    }

    public boolean isAlive() {
        return world.isAlive(id);
    }

    public <M extends Module<Entity>> M attach(ModuleType<M, Entity> type) {
        return world.engine().modules().attach(this, type);
    }

    public <M extends Module<Entity>> M get(ModuleType<M, Entity> type) {
        return modules.get(type);
    }

    public boolean has(ModuleType<?, Entity> type) {
        return modules.has(type);
    }

    public boolean detach(ModuleType<?, Entity> type) {
        return type.detach(this);
    }

    /**
     * Detaches every module and frees the slot. Does nothing if the entity is already destroyed. Systems that run on
     * worker threads have to destroy through their {@link xyz.volcanobay.empiric.core.system.CommandBuffer}.
     */
    public void destroy() {
        world.destroy(this);
    }

    @Override
    public AttachmentType<?, ?> attachmentType() {
        return Worlds.entities(world.engine());
    }

    @Override
    public ModuleHolder modules() {
        return modules;
    }

    @Override
    public Side side() {
        return world.side();
    }

    @Override
    public String toString() {
        return "Entity[" + (int) id + "v" + (int) (id >>> 32) + "]";
    }
}
