package xyz.volcanobay.empiric.core.data.value;

/**
 * Two values of any types, for when a class of their own is more than the data needs.
 *
 * <p>In data it reads from {@code [a, b]}, from {@code {"first": a, "second": b}}, from an object with the keys given in
 * {@code @Data(names = {"item", "count"})} on the field or record component, and otherwise from the first two entries of
 * an object. It is written as an object when names are given and as an array when they aren't.
 */
public record Pair<A, B>(A first, B second) {
}
