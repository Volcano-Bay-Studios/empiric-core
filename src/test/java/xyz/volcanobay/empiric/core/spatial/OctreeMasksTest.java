package xyz.volcanobay.empiric.core.spatial;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static xyz.volcanobay.empiric.core.spatial.OctreeMasks.*;

class OctreeMasksTest {

    private static long plane(int axis, int value) {
        long mask = 0;
        for (int x = 0; x < 4; x++) {
            for (int y = 0; y < 4; y++) {
                for (int z = 0; z < 4; z++) {
                    int coordinate = axis == 0 ? x : axis == 1 ? y : z;
                    if (coordinate == value) {
                        mask |= bit(x, y, z);
                    }
                }
            }
        }
        return mask;
    }

    private static long bruteGrow(long seed, long passable) {
        long result = seed;
        for (int x = 0; x < 4; x++) {
            for (int y = 0; y < 4; y++) {
                for (int z = 0; z < 4; z++) {
                    if ((seed & bit(x, y, z)) == 0) {
                        continue;
                    }
                    if (x > 0) {
                        result |= bit(x - 1, y, z);
                    }
                    if (x < 3) {
                        result |= bit(x + 1, y, z);
                    }
                    if (y > 0) {
                        result |= bit(x, y - 1, z);
                    }
                    if (y < 3) {
                        result |= bit(x, y + 1, z);
                    }
                    if (z > 0) {
                        result |= bit(x, y, z - 1);
                    }
                    if (z < 3) {
                        result |= bit(x, y, z + 1);
                    }
                }
            }
        }
        return result & passable;
    }

    @Test
    void planeConstantsMatchCoordinates() {
        assertEquals(plane(0, 0), X0);
        assertEquals(plane(0, 3), X3);
        assertEquals(plane(1, 0), Y0);
        assertEquals(plane(1, 3), Y3);
        assertEquals(plane(2, 0), Z0);
        assertEquals(plane(2, 3), Z3);
    }

    @Test
    void wallSplitsIntoTwoPockets() {
        for (int axis = 0; axis < 3; axis++) {
            long air = ~plane(axis, 1);
            long[] out = new long[MAX_POCKETS];
            assertEquals(2, pockets(air, out));
            assertEquals(air, out[0] | out[1]);
            assertEquals(16, Long.bitCount(out[0]));
            assertEquals(32, Long.bitCount(out[1]));
        }
    }

    @Test
    void diagonalTouchIsNotConnected() {
        long[] out = new long[MAX_POCKETS];
        assertEquals(2, pockets(bit(1, 1, 1) | bit(2, 2, 1), out));
        assertEquals(2, pockets(bit(1, 1, 1) | bit(2, 2, 2), out));
        assertEquals(1, pockets(bit(1, 1, 1) | bit(1, 2, 1), out));
    }

    @Test
    void fullAndEmptyCells() {
        long[] out = new long[MAX_POCKETS];
        assertEquals(1, pockets(ALL, out));
        assertEquals(ALL, out[0]);
        assertEquals(0, pockets(0, out));
    }

    @Test
    void checkerboardIsTheWorstCase() {
        long checkerboard = 0;
        for (int x = 0; x < 4; x++) {
            for (int y = 0; y < 4; y++) {
                for (int z = 0; z < 4; z++) {
                    if (((x + y + z) & 1) == 0) {
                        checkerboard |= bit(x, y, z);
                    }
                }
            }
        }
        long[] out = new long[MAX_POCKETS];
        assertEquals(MAX_POCKETS, pockets(checkerboard, out));
        for (int i = 0; i < MAX_POCKETS; i++) {
            assertEquals(1, Long.bitCount(out[i]));
        }
    }

    @Test
    void growNeverWrapsAcrossRows() {
        for (int y = 0; y < 4; y++) {
            for (int z = 0; z < 4; z++) {
                assertEquals(0, grow(bit(3, y, z), ALL) & X0);
                assertEquals(0, grow(bit(0, y, z), ALL) & X3);
            }
        }
        for (int x = 0; x < 4; x++) {
            for (int y = 0; y < 4; y++) {
                assertEquals(0, grow(bit(x, y, 3), ALL) & Z0);
                assertEquals(0, grow(bit(x, y, 0), ALL) & Z3);
            }
        }
        assertEquals(0, grow(Y3, ALL) & Y0);
        assertEquals(0, grow(Y0, ALL) & Y3);
    }

    @Test
    void growMatchesBruteForce() {
        Random random = new Random(42);
        for (int i = 0; i < 10_000; i++) {
            long seed = random.nextLong() & random.nextLong() & random.nextLong();
            long passable = random.nextLong() | random.nextLong();
            assertEquals(bruteGrow(seed, passable), grow(seed, passable));
        }
    }

    @Test
    void pocketsPartitionRandomMasks() {
        Random random = new Random(7);
        long[] out = new long[MAX_POCKETS];
        for (int i = 0; i < 10_000; i++) {
            long air = random.nextLong() | random.nextLong();
            int count = pockets(air, out);
            long union = 0;
            for (int p = 0; p < count; p++) {
                assertEquals(0, union & out[p]);
                assertEquals(out[p], flood(Long.lowestOneBit(out[p]), air));
                union |= out[p];
            }
            assertEquals(air, union);
        }
    }

    @Test
    void openFaceCounts() {
        for (int direction = 0; direction < 6; direction++) {
            assertEquals(16, openFace(ALL, direction, ALL));
            assertEquals(0, openFace(ALL & ~face(direction), direction, ALL));
            assertEquals(0, openFace(ALL, direction, ALL & ~face(opposite(direction))));
            assertEquals(16, openFace(ALL & ~face(opposite(direction)), direction, ALL));
        }
    }

    @Test
    void openFaceLinesUpVoxelByVoxel() {
        assertEquals(1, openFace(bit(3, 2, 1), PX, bit(0, 2, 1)));
        assertEquals(0, openFace(bit(3, 2, 1), PX, bit(0, 1, 2)));
        assertEquals(1, openFace(bit(1, 3, 2), PY, bit(1, 0, 2)));
        assertEquals(0, openFace(bit(1, 3, 2), PY, bit(2, 0, 1)));
        assertEquals(1, openFace(bit(2, 1, 0), NZ, bit(2, 1, 3)));
    }

    @Test
    void openFaceIsSymmetric() {
        Random random = new Random(3);
        for (int i = 0; i < 10_000; i++) {
            long a = random.nextLong();
            long b = random.nextLong();
            for (int direction = 0; direction < 6; direction++) {
                assertEquals(openFace(a, direction, b), openFace(b, opposite(direction), a));
            }
        }
        assertNotEquals(openFace(X3, PX, X0), openFace(X3, NX, X0));
    }
}
