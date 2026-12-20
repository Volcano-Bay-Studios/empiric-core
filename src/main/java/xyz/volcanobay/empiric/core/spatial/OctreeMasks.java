package xyz.volcanobay.empiric.core.spatial;

/**
 * Bit tricks for a 4×4×4 cell of voxels packed into one {@code long}.
 *
 * <p>Voxel {@code (x, y, z)}, each 0 to 3, is bit {@link #index(int, int, int)}, which is {@code x | z << 2 | y << 4}.
 * A step of +1 in X is a shift left by 1, in Z by 4, and in Y by 16. Connectivity is always 6-neighbour, so voxels
 * that only touch at an edge or a corner are not connected.
 *
 * <p>Directions are the int constants {@link #NX} to {@link #PZ}. The opposite of {@code d} is {@code d ^ 1} and its
 * axis is {@code d >> 1} (0 = X, 1 = Y, 2 = Z).
 */
public final class OctreeMasks {

    public static final int NX = 0;
    public static final int PX = 1;
    public static final int NY = 2;
    public static final int PY = 3;
    public static final int NZ = 4;
    public static final int PZ = 5;

    /**
     * The most connected components a 64-voxel cell can have, reached by a 3D checkerboard.
     */
    public static final int MAX_POCKETS = 32;

    public static final long ALL = -1L;

    public static final long X0 = 0x1111111111111111L;
    public static final long X3 = 0x8888888888888888L;
    public static final long Y0 = 0x000000000000FFFFL;
    public static final long Y3 = 0xFFFF000000000000L;
    public static final long Z0 = 0x000F000F000F000FL;
    public static final long Z3 = 0xF000F000F000F000L;

    public static final long NOT_X0 = ~X0;
    public static final long NOT_X3 = ~X3;
    public static final long NOT_Z0 = ~Z0;
    public static final long NOT_Z3 = ~Z3;

    private static final long[] FACES = {X0, X3, Y0, Y3, Z0, Z3};

    private OctreeMasks() {
    }

    /**
     * The bit index of voxel {@code (x, y, z)}. Each coordinate must be 0 to 3.
     */
    public static int index(int x, int y, int z) {
        return x | z << 2 | y << 4;
    }

    /**
     * The mask with only voxel {@code (x, y, z)} set. Each coordinate must be 0 to 3.
     */
    public static long bit(int x, int y, int z) {
        return 1L << index(x, y, z);
    }

    public static int opposite(int direction) {
        return direction ^ 1;
    }

    public static int axis(int direction) {
        return direction >> 1;
    }

    /**
     * The 16 voxels on the cell's side facing {@code direction}.
     */
    public static long face(int direction) {
        return FACES[direction];
    }

    /**
     * {@code seed} plus its 6 neighbours, limited to {@code passable}. Bits of {@code seed} outside {@code passable} are dropped.
     */
    public static long grow(long seed, long passable) {
        long grown = seed
                | (seed & NOT_X3) << 1
                | (seed & NOT_X0) >>> 1
                | (seed & NOT_Z3) << 4
                | (seed & NOT_Z0) >>> 4
                | seed << 16
                | seed >>> 16;
        return grown & passable;
    }

    /**
     * Every voxel of {@code passable} that is connected to {@code seed} through {@code passable}.
     */
    public static long flood(long seed, long passable) {
        long current = seed & passable;
        while (true) {
            long next = grow(current, passable);
            if (next == current) {
                return current;
            }
            current = next;
        }
    }

    /**
     * Splits {@code air} into its connected components. Allocates nothing.
     *
     * @param out receives one mask per component, ordered by lowest set bit. Must have room for {@link #MAX_POCKETS}.
     * @return the number of components written to {@code out}
     */
    public static int pockets(long air, long[] out) {
        int count = 0;
        long remaining = air;
        while (remaining != 0) {
            long pocket = flood(Long.lowestOneBit(remaining), remaining);
            out[count++] = pocket;
            remaining &= ~pocket;
        }
        return count;
    }

    /**
     * The voxels of {@code mask} on the side facing {@code direction}, packed into the low 16 bits. Both sides of an
     * axis use the same bit order, so {@code facePlane(a, PX)} lines up bit for bit with {@code facePlane(b, NX)}.
     */
    public static long facePlane(long mask, int direction) {
        return Long.compress(mask, FACES[direction]);
    }

    /**
     * How many voxel faces are open between cell {@code a} and the neighbouring cell {@code b} that lies in
     * {@code direction} from it. Both masks mark open voxels. Returns 0 to 16.
     */
    public static int openFace(long a, int direction, long b) {
        return Long.bitCount(facePlane(a, direction) & facePlane(b, opposite(direction)));
    }
}
