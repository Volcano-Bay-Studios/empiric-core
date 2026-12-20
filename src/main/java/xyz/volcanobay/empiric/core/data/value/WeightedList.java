package xyz.volcanobay.empiric.core.data.value;

import xyz.volcanobay.empiric.core.data.DataException;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.random.RandomGenerator;

/**
 * An immutable list of values that each have a weight, usually for picking one at random.
 *
 * <p>In data it reads from an array whose elements are plain values with weight 1, or objects such as
 * {@code {"weight": 3, "value": X}}. An object without a {@code value} key but with a {@code weight} key is the value
 * itself with {@code weight} removed, so {@code {"weight": 2, "item": "a"}} works for record elements. A single value is
 * a list of one. When the value type can be used as a key, an object such as {@code {"a": 3, "b": 1}} also works.
 */
public final class WeightedList<T> {

    private static final WeightedList<Object> EMPTY = new WeightedList<>(List.of());

    private final List<Entry<T>> entries;
    private final double totalWeight;

    private WeightedList(List<Entry<T>> entries) {
        this.entries = List.copyOf(entries);
        double total = 0;
        for (Entry<T> entry : entries) {
            total += entry.weight();
        }
        this.totalWeight = total;
    }

    @SuppressWarnings("unchecked")
    public static <T> WeightedList<T> empty() {
        return (WeightedList<T>) EMPTY;
    }

    @SafeVarargs
    public static <T> WeightedList<T> of(T... values) {
        Builder<T> builder = builder();
        for (T value : values) {
            builder.add(value);
        }
        return builder.build();
    }

    public static <T> Builder<T> builder() {
        return new Builder<>();
    }

    public List<Entry<T>> entries() {
        return entries;
    }

    public double totalWeight() {
        return totalWeight;
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    public int size() {
        return entries.size();
    }

    /**
     * A random value chosen by weight, or null when the list is empty or every weight is zero.
     */
    public T pick(RandomGenerator random) {
        if (totalWeight <= 0) {
            return null;
        }
        double roll = random.nextDouble() * totalWeight;
        Entry<T> last = null;
        for (Entry<T> entry : entries) {
            if (entry.weight() <= 0) {
                continue;
            }
            last = entry;
            roll -= entry.weight();
            if (roll < 0) {
                return entry.value();
            }
        }
        return last == null ? null : last.value();
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof WeightedList<?> other && entries.equals(other.entries);
    }

    @Override
    public int hashCode() {
        return Objects.hash(entries);
    }

    @Override
    public String toString() {
        return entries.toString();
    }

    public record Entry<T>(T value, double weight) {

        public Entry {
            if (!(weight >= 0) || Double.isInfinite(weight)) {
                throw new DataException("A weight must be a finite number of at least 0 but was " + weight);
            }
        }
    }

    public static final class Builder<T> {

        private final List<Entry<T>> entries = new ArrayList<>();

        private Builder() {
        }

        public Builder<T> add(T value) {
            return add(value, 1);
        }

        public Builder<T> add(T value, double weight) {
            entries.add(new Entry<>(value, weight));
            return this;
        }

        public WeightedList<T> build() {
            return entries.isEmpty() ? empty() : new WeightedList<>(entries);
        }
    }
}
