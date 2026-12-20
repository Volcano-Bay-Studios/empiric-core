package xyz.volcanobay.empiric.core.flow;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class GasFieldShearTest {

    private static final int NX = 6;
    private static final int NY = 3;
    private static final int NZ = 6;
    private static final int AXES = 3;
    private static final double DT = 0.05;
    private static final double AMBIENT = 297;

    private static int id(int x, int y, int z) {
        return x + NX * (z + NZ * y);
    }

    private static int slot(int cell, int axis) {
        return cell * AXES + axis;
    }

    /**
     * A 12 by 6 by 12 m room of 2 m cells, every face paired with the faces beside it.
     */
    private static GasField room() {
        GasField.Builder builder = GasField.builder();
        int cells = NX * NY * NZ;
        for (int y = 0; y < NY; y++) {
            for (int z = 0; z < NZ; z++) {
                for (int x = 0; x < NX; x++) {
                    builder.cell(8, y * 2 + 1);
                }
            }
        }
        int[] faceAt = new int[cells * AXES];
        int count = 0;
        for (int y = 0; y < NY; y++) {
            for (int z = 0; z < NZ; z++) {
                for (int x = 0; x < NX; x++) {
                    int cell = id(x, y, z);
                    faceAt[slot(cell, 0)] = x + 1 < NX ? count++ : -1;
                    if (x + 1 < NX) {
                        builder.face(cell, id(x + 1, y, z), 4, 2);
                    }
                    faceAt[slot(cell, 1)] = y + 1 < NY ? count++ : -1;
                    if (y + 1 < NY) {
                        builder.face(cell, id(x, y + 1, z), 4, 2);
                    }
                    faceAt[slot(cell, 2)] = z + 1 < NZ ? count++ : -1;
                    if (z + 1 < NZ) {
                        builder.face(cell, id(x, y, z + 1), 4, 2);
                    }
                }
            }
        }
        for (int y = 0; y < NY; y++) {
            for (int z = 0; z < NZ; z++) {
                for (int x = 0; x < NX; x++) {
                    int cell = id(x, y, z);
                    for (int axis = 0; axis < AXES; axis++) {
                        int face = faceAt[slot(cell, axis)];
                        if (face < 0) {
                            continue;
                        }
                        if (axis != 0 && x + 1 < NX && faceAt[slot(id(x + 1, y, z), axis)] >= 0) {
                            builder.pair(face, faceAt[slot(id(x + 1, y, z), axis)], 2);
                        }
                        if (axis != 1 && y + 1 < NY && faceAt[slot(id(x, y + 1, z), axis)] >= 0) {
                            builder.pair(face, faceAt[slot(id(x, y + 1, z), axis)], 2);
                        }
                        if (axis != 2 && z + 1 < NZ && faceAt[slot(id(x, y, z + 1), axis)] >= 0) {
                            builder.pair(face, faceAt[slot(id(x, y, z + 1), axis)], 2);
                        }
                    }
                }
            }
        }
        GasField field = builder.build();
        field.addSpecies(0.029, 20.8);
        field.addSpecies(0.032, 21);
        field.fill(new double[]{21500, 0}, AMBIENT, 9.81);
        return field;
    }

    private static GasField.Settings eddy(double eddy) {
        GasField.Settings d = GasField.Settings.DEFAULT;
        return new GasField.Settings(d.gravity(), d.drag(), d.maxSubsteps(), d.courant(), d.outflowLimit(), d.gamma(), d.bulkViscosity(), eddy, d.advection());
    }

    /**
     * The fastest face 5 s after 1000 mol of hot oxygen burst into one cell.
     */
    private static double afterBlast(GasField.Settings settings) {
        GasField field = room();
        field.add(id(1, 0, 1), 1, 1000, 400);
        for (int tick = 0; tick < 100; tick++) {
            field.step(DT, settings);
        }
        return field.maxSpeed();
    }

    /**
     * How high the extra heat sits 10 s after a floor cell is heated, in m.
     */
    private static double plumeHeight(GasField.Settings settings) {
        GasField field = room();
        field.addHeat(id(2, 0, 2), 5.0E5);
        for (int tick = 0; tick < 200; tick++) {
            field.step(DT, settings);
        }
        double weighted = 0;
        double total = 0;
        for (int cell = 0; cell < field.cellCount(); cell++) {
            double extra = field.heatCapacity(cell) * (field.temperature(cell) - AMBIENT);
            weighted += extra * field.height(cell);
            total += extra;
        }
        return weighted / total;
    }

    @Test
    void shearDampingCalmsABlastButLetsHeatRise() {
        double still = afterBlast(eddy(0));
        double damped = afterBlast(GasField.Settings.DEFAULT);
        assertTrue(damped * 3 < still, "the blast's eddies only fell from " + still + " to " + damped + " m/s");
        double free = plumeHeight(eddy(0));
        double held = plumeHeight(GasField.Settings.DEFAULT);
        assertTrue(held > free * 0.95, "damping held the plume down from " + free + " to " + held + " m");
    }

}
