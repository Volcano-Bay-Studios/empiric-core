package xyz.volcanobay.empiric.core.spatial;

/**
 * The result of an octree raycast. Create one and reuse it between calls.
 */
public class OctreeHit {

    public int x;
    public int y;
    public int z;
    public int value;

    /**
     * The face of the hit voxel the ray entered through, as an {@link OctreeMasks} direction constant. A ray moving
     * along +X hits face {@link OctreeMasks#NX}. It is -1 when the ray started inside the voxel.
     */
    public int face;

    /**
     * The distance along the normalized ray direction to the point where the ray entered the voxel.
     */
    public double distance;
}
