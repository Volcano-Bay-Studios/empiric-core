package xyz.volcanobay.empiric.core.sound;

import xyz.volcanobay.empiric.core.sound.node.BuiltinSoundNodes;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** The node types that definitions can use. */
public final class SoundNodeRegistry {

    private final Map<String, SoundNodeType> types = new LinkedHashMap<>();

    /** A registry holding every built-in node. */
    public static SoundNodeRegistry withBuiltins() {
        SoundNodeRegistry registry = new SoundNodeRegistry();
        BuiltinSoundNodes.register(registry);
        return registry;
    }

    /** @throws IllegalArgumentException if the id is already registered */
    public SoundNodeType register(SoundNodeType type) {
        if (types.putIfAbsent(type.id(), type) != null) {
            throw new IllegalArgumentException("Sound node " + type.id() + " is already registered");
        }
        return type;
    }

    /** The type with this id, or null. */
    public SoundNodeType get(String id) {
        return types.get(id);
    }

    public Collection<SoundNodeType> types() {
        return Collections.unmodifiableCollection(types.values());
    }
}
