package xyz.volcanobay.empiric.core.world;

import xyz.volcanobay.empiric.core.EmpiricEngine;
import xyz.volcanobay.empiric.core.attachment.AttachmentType;
import xyz.volcanobay.empiric.core.data.DataBuffer;
import xyz.volcanobay.empiric.core.data.DataContext;
import xyz.volcanobay.empiric.core.module.Side;

import java.util.function.Consumer;

/**
 * The attachment type of {@link Entity}. Entities are looked up by id, in the server world unless a side is given.
 */
public final class EntityAttachmentType extends AttachmentType<Entity, Long> {

    private final EmpiricEngine engine;

    public EntityAttachmentType(EmpiricEngine engine) {
        super("empiric_core:entity");
        this.engine = engine;
    }

    @Override
    public Entity get(Long key) {
        return Worlds.of(engine, Side.SERVER).get(key);
    }

    @Override
    public void writeKey(DataBuffer buffer, Entity attachment, DataContext context) {
        buffer.putLong(attachment.id());
    }

    @Override
    public Entity readKey(DataBuffer buffer, Side side, DataContext context) {
        return Worlds.of(engine, side).get(buffer.takeLong());
    }

    @Override
    public void forEachLoaded(Side side, Consumer<Entity> action) {
        Worlds.of(engine, side).forEach(action);
    }
}
