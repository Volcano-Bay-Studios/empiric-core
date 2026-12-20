package xyz.volcanobay.empiric.core.network;

import it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue;

import java.util.Arrays;
import java.util.Random;

/**
 * A box of whole sections with a class per oct, cuts and loaded flags, flooded oct by oct. Its linking rule is written
 * out here on its own, so it checks the graph's. The top of the box is sky and the bottom is closed.
 */
final class TestWorld {

    final int sectionsX;
    final int sectionsY;
    final int sectionsZ;
    final int sizeX;
    final int sizeY;
    final int sizeZ;
    final byte[] classes;
    final boolean[][] cuts;
    final boolean[] loaded;

    TestWorld(int sectionsX, int sectionsY, int sectionsZ) {
        this.sectionsX = sectionsX;
        this.sectionsY = sectionsY;
        this.sectionsZ = sectionsZ;
        sizeX = sectionsX * 32;
        sizeY = sectionsY * 32;
        sizeZ = sectionsZ * 32;
        classes = new byte[sizeX * sizeY * sizeZ];
        cuts = new boolean[3][classes.length];
        loaded = new boolean[sectionsX * sectionsY * sectionsZ];
        Arrays.fill(loaded, true);
    }

    static TestWorld random(Random random, int sections) {
        TestWorld world = new TestWorld(sections, sections, sections);
        int mode = random.nextInt(3);
        int classCount = 1 + random.nextInt(3);
        if (mode == 0) {
            int scale = 1 << random.nextInt(3);
            double chance = 0.3 + random.nextDouble() * 0.5;
            for (int x = 0; x < world.sizeX; x += scale) {
                for (int y = 0; y < world.sizeY; y += scale) {
                    for (int z = 0; z < world.sizeZ; z += scale) {
                        if (random.nextDouble() < chance) {
                            world.fill(x, y, z, x + scale - 1, y + scale - 1, z + scale - 1, 1 + random.nextInt(classCount));
                        }
                    }
                }
            }
        } else {
            if (mode == 1) {
                world.fill(0, 0, 0, world.sizeX - 1, world.sizeY - 1, world.sizeZ - 1, 1);
            }
            int boxes = 10 + random.nextInt(40);
            for (int i = 0; i < boxes; i++) {
                world.randomBox(random, classCount);
            }
        }
        if (random.nextBoolean()) {
            double chance = random.nextDouble() * 0.05;
            for (int i = 0; i < world.classes.length; i++) {
                if (random.nextDouble() < chance) {
                    world.cuts[random.nextInt(3)][i] = true;
                }
            }
        }
        return world;
    }

    /**
     * Fills a random box and returns its bounds as min x, y, z, max x, y, z.
     */
    int[] randomBox(Random random, int classCount) {
        int x = random.nextInt(sizeX);
        int y = random.nextInt(sizeY);
        int z = random.nextInt(sizeZ);
        int width = 1 + random.nextInt(random.nextBoolean() ? 4 : 40);
        int height = 1 + random.nextInt(random.nextBoolean() ? 4 : 40);
        int depth = 1 + random.nextInt(random.nextBoolean() ? 4 : 40);
        int memberClass = random.nextInt(3) == 0 ? 0 : 1 + random.nextInt(classCount);
        fill(x, y, z, x + width - 1, y + height - 1, z + depth - 1, memberClass);
        return new int[]{x, y, z, Math.min(sizeX - 1, x + width - 1), Math.min(sizeY - 1, y + height - 1), Math.min(sizeZ - 1, z + depth - 1)};
    }

    void fill(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, int memberClass) {
        for (int x = Math.max(0, minX); x <= Math.min(sizeX - 1, maxX); x++) {
            for (int y = Math.max(0, minY); y <= Math.min(sizeY - 1, maxY); y++) {
                for (int z = Math.max(0, minZ); z <= Math.min(sizeZ - 1, maxZ); z++) {
                    classes[index(x, y, z)] = (byte) memberClass;
                }
            }
        }
    }

    void cut(int x, int y, int z, int axis) {
        cuts[axis][index(x, y, z)] = true;
    }

    int index(int x, int y, int z) {
        return x + sizeX * (z + sizeZ * y);
    }

    int x(int index) {
        return index % sizeX;
    }

    int z(int index) {
        return index / sizeX % sizeZ;
    }

    int y(int index) {
        return index / (sizeX * sizeZ);
    }

    int sectionIndex(int sectionX, int sectionY, int sectionZ) {
        return sectionX + sectionsX * (sectionZ + sectionsZ * sectionY);
    }

    boolean loadedAt(int x, int y, int z) {
        return loaded[sectionIndex(x >> 5, y >> 5, z >> 5)];
    }

    /**
     * Whether the oct is a member of a loaded section.
     */
    int classAt(int index) {
        if (!loadedAt(x(index), y(index), z(index))) {
            return 0;
        }
        return classes[index] & 0xFF;
    }

    int neighbour(int index, int axis) {
        int x = x(index) + (axis == 0 ? 1 : 0);
        int y = y(index) + (axis == 1 ? 1 : 0);
        int z = z(index) + (axis == 2 ? 1 : 0);
        if (x >= sizeX || y >= sizeY || z >= sizeZ) {
            return -1;
        }
        return index(x, y, z);
    }

    boolean linked(int index, int positiveNeighbour, int axis, ConnectRule rule) {
        int first = classAt(index);
        int second = classAt(positiveNeighbour);
        return first != 0 && second != 0 && rule.connects(first, second) && !cuts[axis][index];
    }

    /**
     * Whether a member oct sits at the top of the world, under the sky.
     */
    boolean underSky(int index) {
        return y(index) == sizeY - 1;
    }

    /**
     * Whether a member oct has a face on a section border whose other side isn't loaded.
     */
    boolean onFrontier(int index) {
        int x = x(index);
        int y = y(index);
        int z = z(index);
        for (int direction = 0; direction < 6; direction++) {
            int axis = direction >> 1;
            int step = (direction & 1) == 1 ? 1 : -1;
            int local = (axis == 0 ? x : axis == 1 ? y : z) & 31;
            if (local != (step > 0 ? 31 : 0)) {
                continue;
            }
            int nx = x + (axis == 0 ? step : 0);
            int ny = y + (axis == 1 ? step : 0);
            int nz = z + (axis == 2 ? step : 0);
            if (ny < 0 || ny >= sizeY) {
                continue;
            }
            if (nx < 0 || nz < 0 || nx >= sizeX || nz >= sizeZ || !loadedAt(nx, ny, nz)) {
                return true;
            }
        }
        return false;
    }

    int[] flood(ConnectRule rule) {
        int[] labels = new int[classes.length];
        Arrays.fill(labels, -1);
        int next = 0;
        IntArrayFIFOQueue queue = new IntArrayFIFOQueue();
        for (int start = 0; start < classes.length; start++) {
            if (classAt(start) == 0 || labels[start] != -1) {
                continue;
            }
            int label = next++;
            labels[start] = label;
            queue.enqueue(start);
            while (!queue.isEmpty()) {
                int index = queue.dequeueInt();
                int x = x(index);
                int y = y(index);
                int z = z(index);
                for (int axis = 0; axis < 3; axis++) {
                    int up = neighbour(index, axis);
                    if (up >= 0 && labels[up] == -1 && linked(index, up, axis, rule)) {
                        labels[up] = label;
                        queue.enqueue(up);
                    }
                    int downX = x - (axis == 0 ? 1 : 0);
                    int downY = y - (axis == 1 ? 1 : 0);
                    int downZ = z - (axis == 2 ? 1 : 0);
                    if (downX >= 0 && downY >= 0 && downZ >= 0) {
                        int down = index(downX, downY, downZ);
                        if (labels[down] == -1 && linked(down, index, axis, rule)) {
                            labels[down] = label;
                            queue.enqueue(down);
                        }
                    }
                }
            }
        }
        return labels;
    }

    VoxelSection section(int sectionX, int sectionY, int sectionZ) {
        VoxelSection.Builder builder = VoxelSection.builder();
        for (int x = 0; x < 32; x++) {
            for (int y = 0; y < 32; y++) {
                for (int z = 0; z < 32; z++) {
                    int index = index(sectionX * 32 + x, sectionY * 32 + y, sectionZ * 32 + z);
                    builder.set(x, y, z, classes[index] & 0xFF);
                    for (int axis = 0; axis < 3; axis++) {
                        if (cuts[axis][index]) {
                            builder.cut(x, y, z, axis);
                        }
                    }
                }
            }
        }
        return builder.build();
    }

    /**
     * Stages one section as it now is in the world, or its removal when it isn't loaded.
     */
    void stage(RegionGraph graph, int sectionX, int sectionY, int sectionZ) {
        if (loaded[sectionIndex(sectionX, sectionY, sectionZ)]) {
            graph.setSection(sectionX, sectionY, sectionZ, section(sectionX, sectionY, sectionZ));
        } else {
            graph.removeSection(sectionX, sectionY, sectionZ);
        }
    }

    /**
     * Stages every section touching the box, inclusive.
     */
    void stageBox(RegionGraph graph, int[] box) {
        for (int sectionX = box[0] >> 5; sectionX <= box[3] >> 5; sectionX++) {
            for (int sectionY = box[1] >> 5; sectionY <= box[4] >> 5; sectionY++) {
                for (int sectionZ = box[2] >> 5; sectionZ <= box[5] >> 5; sectionZ++) {
                    stage(graph, sectionX, sectionY, sectionZ);
                }
            }
        }
    }

    RegionGraph graph(ConnectRule rule) {
        RegionGraph graph = new RegionGraph(rule, 0, sectionsY - 1);
        for (int sectionX = 0; sectionX < sectionsX; sectionX++) {
            for (int sectionY = 0; sectionY < sectionsY; sectionY++) {
                for (int sectionZ = 0; sectionZ < sectionsZ; sectionZ++) {
                    if (loaded[sectionIndex(sectionX, sectionY, sectionZ)]) {
                        graph.setSection(sectionX, sectionY, sectionZ, section(sectionX, sectionY, sectionZ));
                    }
                }
            }
        }
        graph.flush();
        return graph;
    }
}
