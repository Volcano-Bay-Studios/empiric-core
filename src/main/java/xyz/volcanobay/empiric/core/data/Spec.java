package xyz.volcanobay.empiric.core.data;

import xyz.volcanobay.empiric.core.data.schema.Schema;
import xyz.volcanobay.empiric.core.data.schema.SchemaContext;

import java.util.Objects;

public interface Spec<T> {

    void write(DataBuffer buffer, T value, DataContext context);

    T read(DataBuffer buffer, DataContext context);

    default T update(DataBuffer buffer, T existing, DataContext context) {
        return read(buffer, context);
    }

    default boolean supportsUpdate() {
        return false;
    }

    default Mode defaultMode() {
        return Mode.REPLACE;
    }

    default T copy(T value) {
        return value;
    }

    default T copyInto(T source, T target) {
        return copy(source);
    }

    default boolean same(T first, T second) {
        return Objects.equals(first, second);
    }

    /**
     * A detached image of {@code value} for {@link #matches}. It must share no mutable state with {@code value}.
     */
    default Object capture(T value) {
        return copy(value);
    }

    /**
     * Whether {@code value} still equals what {@link #capture} returned. Neither argument is null.
     */
    @SuppressWarnings("unchecked")
    default boolean matches(T value, Object captured) {
        return same(value, (T) captured);
    }

    default boolean keyed() {
        return false;
    }

    default String toKey(T value) {
        throw new DataException(value + " can't be used as a key");
    }

    default T fromKey(String key) {
        throw new DataException("\"" + key + "\" can't be read as a key");
    }

    default void print(T value, DataPrinter printer) {
        printer.value(value);
    }

    /**
     * What this spec's JSON looks like, for editors. Describe held specs through {@link SchemaContext#describe}, not
     * by calling their {@code describe} directly, so recursive types work. The default is {@link Schema#RAW}, any JSON.
     */
    default Schema describe(SchemaContext context) {
        return Schema.RAW;
    }
}
