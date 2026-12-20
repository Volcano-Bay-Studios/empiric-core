package xyz.volcanobay.empiric.core.ui.bind;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * A value a widget reads and writes, such as a local field or a synced module field.
 */
public interface Property<T> {

    T get();

    void set(T value);

    /**
     * A property that reads and writes through the given functions, such as a field of the screen that shows it.
     */
    static <T> Property<T> of(Supplier<T> get, Consumer<T> set) {
        return new Property<>() {
            @Override
            public T get() {
                return get.get();
            }

            @Override
            public void set(T value) {
                set.accept(value);
            }
        };
    }

    default boolean writable() {
        return true;
    }

    /**
     * Marks the value as changed after it was mutated in place, such as an item list edited through a menu slot.
     */
    default void markChanged() {
    }
}
