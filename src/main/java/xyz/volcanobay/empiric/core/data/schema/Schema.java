package xyz.volcanobay.empiric.core.data.schema;

import xyz.volcanobay.empiric.core.data.tree.DataNode;

import java.util.List;
import java.util.Map;

/**
 * What the JSON of a spec looks like, so editors can build a form for it. Specs describe themselves through
 * {@link xyz.volcanobay.empiric.core.data.Spec#describe}. A spec that doesn't is {@link Raw}, any JSON.
 * <p>
 * A schema describes the form a spec writes. Specs often read looser forms too, such as a lone number for a range.
 */
public sealed interface Schema {

    Raw RAW = new Raw("");
    Bool BOOL = new Bool();
    Num INT = new Num(true, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY);
    Num DECIMAL = new Num(false, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY);
    Text TEXT = new Text("");

    /**
     * Any JSON. {@code format} names what it holds when editors may know it, such as {@code "item_stack"}, or is empty.
     */
    record Raw(String format) implements Schema {
    }

    record Bool() implements Schema {
    }

    /**
     * A number between {@code min} and {@code max}, both included. Unbounded ends are infinite.
     */
    record Num(boolean integer, double min, double max) implements Schema {

        public Num range(double min, double max) {
            return new Num(integer, Math.max(this.min, min), Math.min(this.max, max));
        }
    }

    /**
     * A string. {@code format} is empty for free text, or names what the text holds, such as {@code "id"},
     * {@code "uuid"}, {@code "color"}, {@code "duration"}, {@code "instant"} or {@code "char"}. Other formats may be added.
     */
    record Text(String format) implements Schema {
    }

    /**
     * The id of an entry of a registry or data type, such as {@code "minecraft:block"}. When {@code tags} is true it
     * may also be a {@code #tag} of that registry.
     */
    record Ref(String registry, boolean tags) implements Schema {

        public Ref(String registry) {
            this(registry, false);
        }
    }

    /**
     * The id of an entry of {@code registry} written as a string, or the value written inline as {@code inline}
     * describes. {@code registry} is a data type id such as {@code "ssmc:item_shapes"}, with the same meaning as
     * {@link Ref#registry}.
     */
    record RefOr(String registry, Schema inline) implements Schema {

        public Ref ref() {
            return new Ref(registry);
        }
    }

    /**
     * One of a fixed set of strings.
     */
    record Choice(List<String> values) implements Schema {
    }

    record ListOf(Schema element, boolean unique) implements Schema {
    }

    /**
     * A JSON object whose keys are values of {@code key} written as strings.
     */
    record MapOf(Schema key, Schema value) implements Schema {
    }

    /**
     * {@code inner} or null.
     */
    record Nullable(Schema inner) implements Schema {
    }

    /**
     * An array with one element of each part, in order.
     */
    record Tuple(List<Schema> parts) implements Schema {
    }

    /**
     * A JSON object. Missing fields keep their defaults. {@code doc} describes the object, or is empty. {@code extra}
     * describes keys that aren't fields, or is null when there are none. {@code defaults} is the object with every
     * field at its default, or null if unknown.
     */
    record Obj(String name, String doc, List<Field> fields, Schema extra, DataNode defaults) implements Schema {

        public Obj(String name, List<Field> fields) {
            this(name, "", fields, null, null);
        }

        public Field field(String id) {
            for (Field field : fields) {
                if (field.id().equals(id)) {
                    return field;
                }
            }
            return null;
        }
    }

    /**
     * One of several kinds, written as {@code ["kind id", value]}.
     */
    record Variants(Map<String, Schema> byId) implements Schema {
    }

    /**
     * The schema stored under {@code name} in the document's definitions. Recursive types use it.
     */
    record Named(String name) implements Schema {
    }

    /**
     * {@code doc} is empty when the field has none.
     */
    record Field(String id, List<String> aliases, Schema schema, String doc) {

        public Field(String id, Schema schema) {
            this(id, List.of(), schema, "");
        }
    }
}
