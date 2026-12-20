package xyz.volcanobay.empiric.core.network;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.spatial.OctreeMasks;

import static org.junit.jupiter.api.Assertions.*;

class VoxelSectionTest {

    @Test
    void emptyAndFullBuildsAreShared() {
        assertSame(VoxelSection.EMPTY, VoxelSection.builder().build());
        VoxelSection.Builder builder = VoxelSection.builder();
        fill(builder, 3);
        assertSame(VoxelSection.full(3), builder.build());
        assertSame(VoxelSection.EMPTY, VoxelSection.of(new long[VoxelSection.CELLS], 1));
        long[] all = new long[VoxelSection.CELLS];
        java.util.Arrays.fill(all, OctreeMasks.ALL);
        assertSame(VoxelSection.full(1), VoxelSection.of(all, 1));
    }

    @Test
    void aCutOrASecondClassKeepsAFullSectionMixed() {
        VoxelSection.Builder cut = VoxelSection.builder();
        fill(cut, 1);
        cut.cut(5, 5, 5, 0);
        VoxelSection section = cut.build();
        assertFalse(section.isFull());
        assertTrue(section.hasCuts());
        assertEquals(VoxelSection.OCTS, section.octCount());

        VoxelSection.Builder classes = VoxelSection.builder();
        fill(classes, 1);
        classes.set(0, 0, 0, 2);
        VoxelSection mixed = classes.build();
        assertFalse(mixed.isFull());
        assertTrue(mixed.hasClasses());
        assertEquals(0, mixed.uniformClass());
        assertEquals(2, mixed.memberClass(0, 0, 0));
        assertEquals(1, mixed.memberClass(1, 0, 0));
    }

    @Test
    void pocketsFollowCutsAndClasses() {
        long[] out = new long[VoxelSection.MAX_POCKETS];
        VoxelSection cut = VoxelSection.builder().set(0, 0, 0, 1).set(1, 0, 0, 1).cut(0, 0, 0, 0).build();
        assertEquals(2, cut.pockets(0, ConnectRule.ANY, out));

        VoxelSection classes = VoxelSection.builder().set(0, 0, 0, 1).set(1, 0, 0, 2).build();
        assertEquals(2, classes.pockets(0, ConnectRule.SAME_CLASS, out));
        assertEquals(1, classes.pockets(0, ConnectRule.ANY, out));
        assertEquals(OctreeMasks.bit(0, 0, 0) | OctreeMasks.bit(1, 0, 0), out[0]);
    }

    private static void fill(VoxelSection.Builder builder, int memberClass) {
        for (int x = 0; x < 32; x++) {
            for (int y = 0; y < 32; y++) {
                for (int z = 0; z < 32; z++) {
                    builder.set(x, y, z, memberClass);
                }
            }
        }
    }
}
