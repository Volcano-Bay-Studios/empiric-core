package xyz.volcanobay.empiric.core.data.spec;

import xyz.volcanobay.empiric.core.data.*;
import xyz.volcanobay.empiric.core.data.schema.Schema;
import xyz.volcanobay.empiric.core.data.schema.SchemaContext;

/**
 * A spec that works exactly like {@code inner} and describes itself to editors as {@code schema}. Use it to give a
 * schema to a spec that can't describe itself.
 */
public record DescribedSpec<T>(Spec<T> inner, Schema schema) implements Spec<T> {

    public static <T> Spec<T> of(Spec<T> inner, Schema schema) {
        return new DescribedSpec<>(inner, schema);
    }

    @Override
    public Schema describe(SchemaContext context) {
        return schema;
    }

    @Override
    public void write(DataBuffer buffer, T value, DataContext context) {
        inner.write(buffer, value, context);
    }

    @Override
    public T read(DataBuffer buffer, DataContext context) {
        return inner.read(buffer, context);
    }

    @Override
    public T update(DataBuffer buffer, T existing, DataContext context) {
        return inner.update(buffer, existing, context);
    }

    @Override
    public boolean supportsUpdate() {
        return inner.supportsUpdate();
    }

    @Override
    public Mode defaultMode() {
        return inner.defaultMode();
    }

    @Override
    public T copy(T value) {
        return inner.copy(value);
    }

    @Override
    public T copyInto(T source, T target) {
        return inner.copyInto(source, target);
    }

    @Override
    public boolean same(T first, T second) {
        return inner.same(first, second);
    }

    @Override
    public Object capture(T value) {
        return inner.capture(value);
    }

    @Override
    public boolean matches(T value, Object captured) {
        return inner.matches(value, captured);
    }

    @Override
    public boolean keyed() {
        return inner.keyed();
    }

    @Override
    public String toKey(T value) {
        return inner.toKey(value);
    }

    @Override
    public T fromKey(String key) {
        return inner.fromKey(key);
    }

    @Override
    public void print(T value, DataPrinter printer) {
        inner.print(value, printer);
    }
}
