package xyz.volcanobay.empiric.core.data.spec;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.*;
import xyz.volcanobay.empiric.core.data.*;

import java.util.Map;
import java.util.function.Supplier;

public final class FastutilSpecs {

    private static final Slot<Integer> INT = new Slot<>(PrimitiveSpecs.INT, Mode.REPLACE);
    private static final Slot<Long> LONG = new Slot<>(PrimitiveSpecs.LONG, Mode.REPLACE);
    private static final Slot<Float> FLOAT = new Slot<>(PrimitiveSpecs.FLOAT, Mode.REPLACE);
    private static final Slot<Double> DOUBLE = new Slot<>(PrimitiveSpecs.DOUBLE, Mode.REPLACE);

    public static final SpecFactory OBJECT_MAPS = (type, raw, resolution, registry) -> {
        Mode own = registry.mode(type, resolution, true, Mode.REPLACE);
        if (Int2ObjectMap.class.isAssignableFrom(raw)) {
            return map(Int2ObjectOpenHashMap::new, INT, registry.slot(Types.argument(type, 0), resolution.child(own)));
        }
        if (Long2ObjectMap.class.isAssignableFrom(raw)) {
            return map(Long2ObjectOpenHashMap::new, LONG, registry.slot(Types.argument(type, 0), resolution.child(own)));
        }
        if (Object2IntMap.class.isAssignableFrom(raw)) {
            return map(Object2IntOpenHashMap::new, registry.slot(Types.argument(type, 0), resolution.child(Mode.REPLACE)), INT);
        }
        if (Object2LongMap.class.isAssignableFrom(raw)) {
            return map(Object2LongOpenHashMap::new, registry.slot(Types.argument(type, 0), resolution.child(Mode.REPLACE)), LONG);
        }
        if (Object2FloatMap.class.isAssignableFrom(raw)) {
            return map(Object2FloatOpenHashMap::new, registry.slot(Types.argument(type, 0), resolution.child(Mode.REPLACE)), FLOAT);
        }
        if (Object2DoubleMap.class.isAssignableFrom(raw)) {
            return map(Object2DoubleOpenHashMap::new, registry.slot(Types.argument(type, 0), resolution.child(Mode.REPLACE)), DOUBLE);
        }
        return null;
    };

    private FastutilSpecs() {
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Spec<?> map(Supplier<? extends Map> factory, Slot<?> key, Slot<?> value) {
        return new CollectionSpecs.MapSpec<>((Supplier) factory, key, value);
    }

    public static void register(SpecRegistry registry) {
        registry.register(OBJECT_MAPS);
    }
}
