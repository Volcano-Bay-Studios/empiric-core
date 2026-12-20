package xyz.volcanobay.empiric.core.world;

import xyz.volcanobay.empiric.core.EmpiricEngine;
import xyz.volcanobay.empiric.core.module.Side;

import java.util.IdentityHashMap;
import java.util.Map;

public final class Worlds {

    private static final Map<EmpiricEngine, EntityAttachmentType> TYPES = new IdentityHashMap<>();
    private static final Map<EmpiricEngine, World[]> WORLDS = new IdentityHashMap<>();

    public static synchronized EntityAttachmentType entities(EmpiricEngine engine) {
        return TYPES.computeIfAbsent(engine, e -> e.modules().registerAttachment(new EntityAttachmentType(e)));
    }

    public static synchronized World of(EmpiricEngine engine, Side side) {
        if (side == Side.NONE) {
            throw new IllegalArgumentException("There is no world on side NONE");
        }
        World[] worlds = WORLDS.computeIfAbsent(engine, e -> new World[2]);
        if (worlds[side.ordinal()] == null) {
            worlds[side.ordinal()] = new World(engine, side);
        }
        return worlds[side.ordinal()];
    }
}
