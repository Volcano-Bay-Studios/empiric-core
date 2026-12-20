package xyz.volcanobay.empiric.core.network;

/**
 * Which member classes of a network type join when their octs touch. Classes run from 1 to
 * {@link VoxelSection#MAX_CLASS}. Every class must connect to itself.
 */
@FunctionalInterface
public interface ConnectRule {

    /**
     * Every member joins every other member it touches.
     */
    ConnectRule ANY = (first, second) -> true;
    /**
     * Members only join members of their own class, such as pipes of one colour.
     */
    ConnectRule SAME_CLASS = (first, second) -> first == second;

    boolean connects(int first, int second);
}
