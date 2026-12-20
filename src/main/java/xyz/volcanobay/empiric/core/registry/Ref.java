package xyz.volcanobay.empiric.core.registry;

import java.util.function.Supplier;

/**
 * A handle to a registered value that is filled in once the value exists.
 */
public final class Ref<T> implements Supplier<T> {

    private volatile String id;
    private volatile T value;
    private volatile boolean bound;
    private final Supplier<? extends T> factory;

    private Ref(Supplier<? extends T> factory) {
        this.factory = factory;
    }

    public static <T> Ref<T> create() {
        return new Ref<>(null);
    }

    /**
     * A ref whose {@code @Register} field builds its value with {@code factory} instead of the registry's default construction.
     * The factory runs once, when the entry registers. Adapter-specific construction such as {@code @ValidBlocks} or
     * {@code @BlockProps} is skipped, but registration side effects such as a block's auto {@code BlockItem} still happen.
     */
    public static <T> Ref<T> of(Supplier<? extends T> factory) {
        return new Ref<>(factory);
    }

    /**
     * @throws IllegalStateException if the value isn't registered yet
     */
    @Override
    public T get() {
        if (!bound) {
            throw new IllegalStateException((id == null ? "an unregistered ref" : id) + " isn't registered yet");
        }
        return value;
    }

    /**
     * The registered id, or null until it is known.
     */
    public String id() {
        return id;
    }

    public boolean isBound() {
        return bound;
    }

    /**
     * For registration adapters. Binding the same value again does nothing.
     *
     * @throws IllegalStateException if the ref is already bound to a different value
     */
    public synchronized void bind(String id, T value) {
        if (bound) {
            if (this.value != value) {
                throw new IllegalStateException(this.id + " is already bound to a different value");
            }
            return;
        }
        this.id = id;
        this.value = value;
        this.bound = true;
    }

    synchronized void unbind() {
        this.id = null;
        this.value = null;
        this.bound = false;
    }

    Supplier<? extends T> factory() {
        return factory;
    }

    void bindId(String id) {
        this.id = id;
    }
}
