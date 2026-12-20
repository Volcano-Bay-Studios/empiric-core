package xyz.volcanobay.empiric.core.network;

/**
 * Packs the coordinates of a 32³-oct section into a long, with 22 bits of x, 22 bits of z and 20 bits of y, each signed.
 * Section {@code (sx, sy, sz)} covers octs {@code sx * 32} up to {@code sx * 32 + 31} on each axis.
 */
public final class SectionKeys {

    private SectionKeys() {
    }

    public static long pack(int sectionX, int sectionY, int sectionZ) {
        return ((long) sectionX & 0x3FFFFF) << 42 | ((long) sectionZ & 0x3FFFFF) << 20 | (sectionY & 0xFFFFF);
    }

    public static int x(long key) {
        return (int) (key >> 42);
    }

    public static int z(long key) {
        return (int) (key << 22 >> 42);
    }

    public static int y(long key) {
        return (int) (key << 44 >> 44);
    }

    /**
     * The key of the section next to {@code key} in an {@code OctreeMasks} direction.
     */
    public static long offset(long key, int direction) {
        int step = (direction & 1) == 1 ? 1 : -1;
        int axis = direction >> 1;
        return pack(x(key) + (axis == 0 ? step : 0), y(key) + (axis == 1 ? step : 0), z(key) + (axis == 2 ? step : 0));
    }

    /**
     * The key of the section holding the oct.
     */
    public static long of(long octX, long octY, long octZ) {
        return pack((int) Math.floorDiv(octX, 32L), (int) Math.floorDiv(octY, 32L), (int) Math.floorDiv(octZ, 32L));
    }
}
