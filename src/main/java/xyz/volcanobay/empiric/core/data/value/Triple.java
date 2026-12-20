package xyz.volcanobay.empiric.core.data.value;

/**
 * Three values of any types. It reads and writes like {@link Pair}, with the keys {@code first}, {@code second} and
 * {@code third} when no names are given.
 */
public record Triple<A, B, C>(A first, B second, C third) {
}
