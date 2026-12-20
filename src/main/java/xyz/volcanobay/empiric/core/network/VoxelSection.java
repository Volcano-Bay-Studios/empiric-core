package xyz.volcanobay.empiric.core.network;

import xyz.volcanobay.empiric.core.spatial.OctreeMasks;

/**
 * Which octs of one 32³ section belong to a network type. A snapshot never changes once built, so it is safe to read
 * from any thread.
 *
 * <p>The section is split into 8³ cells of 4³ octs. Cell {@code c} is {@code cx | cz << 3 | cy << 6}, and inside a cell
 * each oct is the bit {@link OctreeMasks#index(int, int, int)}. An oct index is {@code cell << 6 | bit}.
 *
 * <p>Each member has a class from 1 to {@link #MAX_CLASS}, which a {@link ConnectRule} uses to decide which members
 * join. A cut blocks the face between an oct and its neighbour on the positive side of one axis, even when both are
 * members. Empty and full sections are shared instances that hold no arrays.
 */
public final class VoxelSection {

    public static final int SIZE = 32;
    public static final int CELLS = 512;
    public static final int OCTS = SIZE * SIZE * SIZE;
    public static final int MAX_CLASS = 255;
    /**
     * The most groups one cell can split into, one per oct once classes or cuts are in play.
     */
    public static final int MAX_POCKETS = 64;

    public static final VoxelSection EMPTY = new VoxelSection(null, false, 0, null, null);

    private static final VoxelSection[] FULL = new VoxelSection[MAX_CLASS + 1];

    private final long[] members;
    private final boolean full;
    private final int uniformClass;
    private final byte[] classes;
    private final long[] cuts;
    private final int octCount;

    private VoxelSection(long[] members, boolean full, int uniformClass, byte[] classes, long[] cuts) {
        this.members = members;
        this.full = full;
        this.uniformClass = uniformClass;
        this.classes = classes;
        this.cuts = cuts;
        int count = 0;
        if (members != null) {
            for (long mask : members) {
                count += Long.bitCount(mask);
            }
        } else if (full) {
            count = OCTS;
        }
        this.octCount = count;
    }

    /**
     * The shared section whose every oct is a member of {@code memberClass}, with no cuts.
     */
    public static VoxelSection full(int memberClass) {
        checkClass(memberClass);
        VoxelSection section = FULL[memberClass];
        if (section == null) {
            section = new VoxelSection(null, true, memberClass, null, null);
            FULL[memberClass] = section;
        }
        return section;
    }

    /**
     * A section whose members all have one class, from one mask per cell. Returns a shared instance when it is empty or
     * full. The array is kept, so don't change it afterwards.
     */
    public static VoxelSection of(long[] members, int memberClass) {
        checkClass(memberClass);
        boolean any = false;
        boolean all = true;
        for (long mask : members) {
            any |= mask != 0;
            all &= mask == OctreeMasks.ALL;
        }
        if (!any) {
            return EMPTY;
        }
        if (all) {
            return full(memberClass);
        }
        return new VoxelSection(members, false, memberClass, null, null);
    }

    public static Builder builder() {
        return new Builder();
    }

    public static int cell(int cellX, int cellY, int cellZ) {
        return cellX | cellZ << 3 | cellY << 6;
    }

    /**
     * The oct index of section-local oct coordinates, each 0 to 31.
     */
    public static int octIndex(int x, int y, int z) {
        return cell(x >> 2, y >> 2, z >> 2) << 6 | OctreeMasks.index(x & 3, y & 3, z & 3);
    }

    public boolean isEmpty() {
        return members == null && !full;
    }

    /**
     * Whether every oct is a member of one class with no cuts. Such a section is a single node of a graph.
     */
    public boolean isFull() {
        return full;
    }

    public boolean hasClasses() {
        return classes != null;
    }

    public boolean hasCuts() {
        return cuts != null;
    }

    /**
     * The class shared by every member, or 0 when the members have different classes.
     */
    public int uniformClass() {
        return classes == null ? uniformClass : 0;
    }

    /**
     * The member octs of a cell, as an {@link OctreeMasks} mask.
     */
    public long cellMask(int cell) {
        if (members == null) {
            return full ? OctreeMasks.ALL : 0;
        }
        return members[cell];
    }

    /**
     * The class of the oct at {@code bit} of {@code cell}, 0 when it isn't a member.
     */
    public int memberClass(int cell, int bit) {
        if ((cellMask(cell) >>> bit & 1) == 0) {
            return 0;
        }
        return classes == null ? uniformClass : classes[cell << 6 | bit] & 0xFF;
    }

    /**
     * Whether the face between the oct and its neighbour on the positive side of {@code axis} is cut.
     */
    public boolean cut(int axis, int cell, int bit) {
        return cuts != null && (cuts[axis * CELLS + cell] >>> bit & 1) != 0;
    }

    public int memberClass(int x, int y, int z) {
        int index = octIndex(x, y, z);
        return memberClass(index >> 6, index & 63);
    }

    public int octCount() {
        return octCount;
    }

    /**
     * Splits the members of a cell into the groups that connect inside it, ordered by lowest bit. Allocates nothing.
     *
     * @param out receives one mask per group. Must have room for {@link #MAX_POCKETS}.
     * @return the number of groups
     */
    public int pockets(int cell, ConnectRule rule, long[] out) {
        long remaining = cellMask(cell);
        if (classes == null && cuts == null) {
            return OctreeMasks.pockets(remaining, out);
        }
        int count = 0;
        while (remaining != 0) {
            long pocket = Long.lowestOneBit(remaining);
            long frontier = pocket;
            while (frontier != 0) {
                long next = 0;
                while (frontier != 0) {
                    int bit = Long.numberOfTrailingZeros(frontier);
                    frontier &= frontier - 1;
                    for (int direction = 0; direction < 6; direction++) {
                        int neighbour = neighbourBit(bit, direction);
                        if (neighbour < 0) {
                            continue;
                        }
                        long neighbourBit = 1L << neighbour;
                        if ((remaining & neighbourBit) == 0 || (pocket & neighbourBit) != 0) {
                            continue;
                        }
                        if (linked(this, cell, bit, this, cell, neighbour, direction, rule)) {
                            pocket |= neighbourBit;
                            next |= neighbourBit;
                        }
                    }
                }
                frontier = next;
            }
            out[count++] = pocket;
            remaining &= ~pocket;
        }
        return count;
    }

    /**
     * The memory held by this snapshot's arrays, in bytes. Shared sections hold none.
     */
    public long memoryBytes() {
        long bytes = 0;
        if (members != null) {
            bytes += 16 + members.length * 8L;
        }
        if (classes != null) {
            bytes += 16 + classes.length;
        }
        if (cuts != null) {
            bytes += 16 + cuts.length * 8L;
        }
        return bytes;
    }

    /**
     * Whether two member octs that touch join. The oct at {@code bitB} of {@code cellB} in {@code b} lies in
     * {@code direction} from the oct at {@code bitA} of {@code cellA} in {@code a}.
     */
    static boolean linked(VoxelSection a, int cellA, int bitA, VoxelSection b, int cellB, int bitB, int direction, ConnectRule rule) {
        int first = a.memberClass(cellA, bitA);
        int second = b.memberClass(cellB, bitB);
        if (first == 0 || second == 0 || !rule.connects(first, second)) {
            return false;
        }
        int axis = direction >> 1;
        if ((direction & 1) == 1) {
            return !a.cut(axis, cellA, bitA);
        }
        return !b.cut(axis, cellB, bitB);
    }

    /**
     * The bit of the neighbour of {@code bit} in {@code direction} inside the same cell, or -1 outside it.
     */
    static int neighbourBit(int bit, int direction) {
        int x = bit & 3;
        int z = bit >> 2 & 3;
        int y = bit >> 4;
        int step = (direction & 1) == 1 ? 1 : -1;
        switch (direction >> 1) {
            case 0 -> x += step;
            case 1 -> y += step;
            default -> z += step;
        }
        if (x < 0 || x > 3 || y < 0 || y > 3 || z < 0 || z > 3) {
            return -1;
        }
        return OctreeMasks.index(x, y, z);
    }

    private static void checkClass(int memberClass) {
        if (memberClass < 1 || memberClass > MAX_CLASS) {
            throw new IllegalArgumentException("Member class must be 1 to " + MAX_CLASS + ", was " + memberClass);
        }
    }

    /**
     * Builds a section oct by oct. Not thread-safe.
     */
    public static final class Builder {

        private final byte[] classes = new byte[OCTS];
        private long[] cuts;

        private Builder() {
        }

        /**
         * Sets the class of a section-local oct, 0 for not a member.
         */
        public Builder set(int x, int y, int z, int memberClass) {
            if (memberClass != 0) {
                checkClass(memberClass);
            }
            classes[octIndex(x, y, z)] = (byte) memberClass;
            return this;
        }

        /**
         * Cuts the face between a section-local oct and its neighbour on the positive side of {@code axis}.
         */
        public Builder cut(int x, int y, int z, int axis) {
            if (cuts == null) {
                cuts = new long[3 * CELLS];
            }
            int index = octIndex(x, y, z);
            cuts[axis * CELLS + (index >> 6)] |= 1L << (index & 63);
            return this;
        }

        public VoxelSection build() {
            long[] members = new long[CELLS];
            int first = 0;
            boolean mixed = false;
            int count = 0;
            for (int i = 0; i < OCTS; i++) {
                int memberClass = classes[i] & 0xFF;
                if (memberClass == 0) {
                    continue;
                }
                members[i >> 6] |= 1L << (i & 63);
                count++;
                if (first == 0) {
                    first = memberClass;
                } else if (memberClass != first) {
                    mixed = true;
                }
            }
            if (count == 0) {
                return EMPTY;
            }
            boolean anyCut = false;
            if (cuts != null) {
                for (long mask : cuts) {
                    anyCut |= mask != 0;
                }
            }
            if (count == OCTS && !mixed && !anyCut) {
                return full(first);
            }
            return new VoxelSection(members, false, mixed ? 0 : first, mixed ? classes.clone() : null, anyCut ? cuts.clone() : null);
        }
    }
}
