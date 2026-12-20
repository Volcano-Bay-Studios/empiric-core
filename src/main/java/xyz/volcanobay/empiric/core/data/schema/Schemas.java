package xyz.volcanobay.empiric.core.data.schema;

import xyz.volcanobay.empiric.core.data.Range;

import java.util.Collections;

/**
 * Helpers for specs that describe themselves.
 */
public final class Schemas {

    private Schemas() {
    }

    /**
     * The schema of a primitive or boxed primitive class, or {@link Schema#RAW} for any other class.
     */
    public static Schema primitive(Class<?> type) {
        if (type == boolean.class || type == Boolean.class) {
            return Schema.BOOL;
        }
        if (type == int.class || type == Integer.class || type == long.class || type == Long.class || type == short.class || type == Short.class || type == byte.class || type == Byte.class) {
            return Schema.INT;
        }
        if (type == float.class || type == Float.class || type == double.class || type == Double.class) {
            return Schema.DECIMAL;
        }
        if (type == char.class || type == Character.class) {
            return new Schema.Text("char");
        }
        return Schema.RAW;
    }

    /**
     * The schema narrowed to a range, if it is a number or a nullable number. Null leaves it as it is.
     */
    public static Schema ranged(Schema schema, Range range) {
        if (range == null) {
            return schema;
        }
        if (schema instanceof Schema.Num num) {
            return num.range(range.min(), range.max());
        }
        if (schema instanceof Schema.Nullable(Schema.Num num)) {
            return new Schema.Nullable(num.range(range.min(), range.max()));
        }
        return schema;
    }

    /**
     * An array of {@code count} values that all have the schema {@code part}, such as the three numbers of a position.
     */
    public static Schema tuple(Schema part, int count) {
        return new Schema.Tuple(Collections.nCopies(count, part));
    }
}
