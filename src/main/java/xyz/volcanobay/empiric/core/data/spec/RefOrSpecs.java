package xyz.volcanobay.empiric.core.data.spec;

import xyz.volcanobay.empiric.core.data.DataBuffer;
import xyz.volcanobay.empiric.core.data.DataContext;
import xyz.volcanobay.empiric.core.data.DataException;
import xyz.volcanobay.empiric.core.data.Mode;
import xyz.volcanobay.empiric.core.data.Resolution;
import xyz.volcanobay.empiric.core.data.Slot;
import xyz.volcanobay.empiric.core.data.Spec;
import xyz.volcanobay.empiric.core.data.SpecFactory;
import xyz.volcanobay.empiric.core.data.SpecRegistry;
import xyz.volcanobay.empiric.core.data.schema.Schema;
import xyz.volcanobay.empiric.core.data.schema.SchemaContext;
import xyz.volcanobay.empiric.core.data.tree.DataNode;
import xyz.volcanobay.empiric.core.data.tree.TreeDataBuffer;

import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * Specs for a value that is either the id of a data entry or the same value written inline. The holder keeps exactly one
 * of the two and the other is null.
 */
public final class RefOrSpecs {

    private RefOrSpecs() {
    }

    /**
     * A factory for the holder type, to register with {@code SpecRegistry.register(SpecFactory)}.
     * <p>
     * In keyed (JSON) form a string reads as a reference and anything else reads as the inline value, where null counts
     * as an empty object. Writing gives the reference string when {@code ref} returns one and the inline value
     * otherwise. In packed form a boolean says which of the two follows.
     * <p>
     * The spec describes itself as {@link Schema.RefOr}, so editors offer a choice between pointing at a file and
     * writing the value in place.
     *
     * @param holder the holder class this factory handles
     * @param inlineType the type of the inline value
     * @param registry the data type id the reference points into, such as {@code "ssmc:item_shapes"}, as in {@link Schema.Ref#registry}
     * @param make builds a holder from a reference id with a null inline value, or from a null id and an inline value
     * @param ref the reference id of a holder, or null when it holds an inline value
     * @param inline the inline value of a holder, or null when it holds a reference
     */
    public static <R, T> SpecFactory factory(Class<R> holder, Class<T> inlineType, String registry, BiFunction<String, T, R> make, Function<R, String> ref, Function<R, T> inline) {
        return (type, raw, resolution, specs) -> {
            if (raw != holder) {
                return null;
            }
            Slot<T> slot = new Slot<>(inlineSpec(specs, inlineType, resolution), Mode.REPLACE);
            return new HolderSpec<>(slot, registry, make, ref, inline);
        };
    }

    // A registered spec or a @SelfSpec class wins. A plain class of @Data fields has neither, so it is read field by field
    @SuppressWarnings("unchecked")
    private static <T> Spec<T> inlineSpec(SpecRegistry specs, Class<T> inlineType, Resolution resolution) {
        try {
            return (Spec<T>) specs.spec(inlineType, resolution.child(Mode.REPLACE));
        } catch (DataException e) {
            if (inlineType.isRecord()) {
                throw e;
            }
            return specs.objectSpec(inlineType, resolution.child(Mode.REPLACE));
        }
    }

    private record HolderSpec<R, T>(Slot<T> slot, String registry, BiFunction<String, T, R> make, Function<R, String> ref, Function<R, T> inline) implements Spec<R> {

        @Override
        public Schema describe(SchemaContext context) {
            return new Schema.RefOr(registry, context.describe(slot.spec()));
        }

        @Override
        public void write(DataBuffer buffer, R value, DataContext context) {
            String id = ref.apply(value);
            if (buffer.structured()) {
                if (id != null) {
                    buffer.putNode(DataNode.of(id));
                    return;
                }
                TreeDataBuffer writer = TreeDataBuffer.writer();
                slot.write(writer, inline.apply(value), context);
                buffer.putNode(writer.result());
                return;
            }
            buffer.putBoolean(id != null);
            if (id != null) {
                buffer.putString(id);
            } else {
                slot.write(buffer, inline.apply(value), context);
            }
        }

        @Override
        public R read(DataBuffer buffer, DataContext context) {
            if (buffer.structured()) {
                DataNode node = buffer.takeNode();
                if (node.kind() == DataNode.Kind.STRING) {
                    return make.apply(node.asString(), null);
                }
                DataNode object = node.isNull() ? DataNode.object() : node;
                return make.apply(null, slot.read(TreeDataBuffer.reader(object), null, context));
            }
            if (buffer.takeBoolean()) {
                return make.apply(buffer.takeString(), null);
            }
            return make.apply(null, slot.read(buffer, null, context));
        }

        @Override
        public boolean same(R first, R second) {
            if (!Objects.equals(ref.apply(first), ref.apply(second))) {
                return false;
            }
            T firstInline = inline.apply(first);
            T secondInline = inline.apply(second);
            if (firstInline == null || secondInline == null) {
                return firstInline == secondInline;
            }
            return slot.spec().same(firstInline, secondInline);
        }
    }
}
