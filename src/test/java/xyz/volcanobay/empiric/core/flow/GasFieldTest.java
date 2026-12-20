package xyz.volcanobay.empiric.core.flow;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GasFieldTest {

    private static final double DT = 0.05;
    private static final double AIR_MOLES = 101325 * 8 / (GasField.R * 293);

    @Test
    void conservesMolesAndHeat() {
        GasField field = box(4, 6, 4);
        int air = field.addSpecies(0.029, 20.8);
        int carbon = field.addSpecies(0.044, 28.5);
        field.fill(new double[]{AIR_MOLES * field.cellCount(), 0}, 293, 9.81);
        field.add(0, carbon, 40, 450);
        field.addHeat(field.cellCount() - 1, 2.0E5);
        double air0 = field.totalMoles(air);
        double carbon0 = field.totalMoles(carbon);
        double heat0 = field.energy();
        for (int tick = 0; tick < 200; tick++) {
            field.step(DT, GasField.Settings.DEFAULT);
        }
        assertEquals(air0, field.totalMoles(air), air0 * 1.0E-9);
        assertEquals(carbon0, field.totalMoles(carbon), carbon0 * 1.0E-9);
        assertEquals(heat0, field.energy(), heat0 * 1.0E-9);
        for (int cell = 0; cell < field.cellCount(); cell++) {
            assertTrue(Double.isFinite(field.temperature(cell)) && field.moles(cell) >= 0, "cell " + cell + " went bad");
        }
    }

    @Test
    void stillAirStaysStill() {
        GasField field = box(3, 10, 3);
        field.addSpecies(0.029, 20.8);
        field.fill(new double[]{AIR_MOLES * field.cellCount()}, 293, 9.81);
        for (int tick = 0; tick < 100; tick++) {
            field.step(DT, GasField.Settings.DEFAULT);
        }
        assertTrue(field.maxSpeed() < 1.0E-3, "still air moved at " + field.maxSpeed() + " m/s");
    }

    @Test
    void hotGasRises() {
        int width = 3;
        int tall = 8;
        GasField field = box(width, tall, width);
        field.addSpecies(0.029, 20.8);
        field.fill(new double[]{AIR_MOLES * field.cellCount()}, 293, 9.81);
        int bottom = index(1, 0, 1, width, tall);
        field.addHeat(bottom, field.heatCapacity(bottom) * 80);
        double before = heatHeight(field, 293);
        for (int tick = 0; tick < 200; tick++) {
            field.step(DT, GasField.Settings.DEFAULT);
        }
        double after = heatHeight(field, 293);
        assertTrue(after > before + 3, "the extra heat only rose from " + before + " m to " + after + " m");
    }

    @Test
    void lightGasRisesAndHeavyGasSinks() {
        int width = 3;
        int tall = 8;
        GasField field = box(width, tall, width);
        int air = field.addSpecies(0.029, 20.8);
        int hydrogen = field.addSpecies(0.002, 20.4);
        int carbon = field.addSpecies(0.044, 28.5);
        field.fill(new double[]{AIR_MOLES * field.cellCount(), 0, 0}, 293, 9.81);
        field.add(index(1, 0, 1, width, tall), hydrogen, 60, 293);
        field.add(index(1, tall - 1, 1, width, tall), carbon, 60, 293);
        double hydrogenBefore = speciesHeight(field, hydrogen);
        double carbonBefore = speciesHeight(field, carbon);
        for (int tick = 0; tick < 200; tick++) {
            field.step(DT, GasField.Settings.DEFAULT);
        }
        double hydrogenAfter = speciesHeight(field, hydrogen);
        double carbonAfter = speciesHeight(field, carbon);
        assertTrue(hydrogenAfter > hydrogenBefore + 2, "hydrogen only rose from " + hydrogenBefore + " m to " + hydrogenAfter + " m");
        assertTrue(carbonAfter < carbonBefore - 2, "carbon dioxide only sank from " + carbonBefore + " m to " + carbonAfter + " m");
        assertTrue(field.totalMoles(air) > 0);
    }

    @Test
    void gasOnlyTravelsThroughFaces() {
        GasField.Builder builder = GasField.builder();
        int length = 30;
        for (int i = 0; i < length; i++) {
            builder.cell(8, 1);
        }
        for (int i = 0; i + 1 < length; i++) {
            builder.face(i, i + 1, 4, 2);
        }
        GasField field = builder.build();
        int air = field.addSpecies(0.029, 20.8);
        int tracer = field.addSpecies(0.044, 28.5);
        field.fill(new double[]{AIR_MOLES * length, 0}, 293, 9.81);
        field.add(0, tracer, 100, 600);
        int substeps = field.step(DT, GasField.Settings.DEFAULT);
        for (int cell = substeps + 1; cell < length; cell++) {
            assertEquals(0, field.moles(cell, tracer), "tracer reached cell " + cell + " after " + substeps + " substeps");
        }
        assertTrue(field.moles(1, tracer) > 0);
        assertTrue(field.totalMoles(air) > 0);
    }

    @Test
    void pressurePulseSettles() {
        GasField field = box(5, 5, 5);
        int air = field.addSpecies(0.029, 20.8);
        field.fill(new double[]{AIR_MOLES * field.cellCount()}, 293, 9.81);
        field.add(index(2, 2, 2, 5, 5), air, AIR_MOLES, 293);
        double peak = 0;
        for (int tick = 0; tick < 600; tick++) {
            field.step(DT, GasField.Settings.DEFAULT);
            peak = Math.max(peak, field.maxSpeed());
        }
        assertTrue(peak > 1, "the pulse never moved anything");
        assertTrue(field.maxSpeed() < 0.05, "still moving at " + field.maxSpeed() + " m/s after 30 s");
        for (int cell = 0; cell < field.cellCount(); cell++) {
            assertTrue(Double.isFinite(field.pressure(cell)), "cell " + cell + " went bad");
        }
    }

    /**
     * A fan in a box, as a boundary linked from one cell to another. It keeps up the speed its pressure gives,
     * {@code √(2·ΔP/ρ)} less what the return path loses, and moves gas only within the field.
     */
    @Test
    void linkedFanKeepsBlowing() {
        GasField field = box(6, 3, 3);
        int air = field.addSpecies(0.029, 20.8);
        field.fill(new double[]{AIR_MOLES * field.cellCount()}, 293, 9.81);
        int intake = index(1, 1, 1, 3, 3);
        int outlet = index(4, 1, 1, 3, 3);
        int fan = field.addBoundary(intake, 0.15, 1, 0);
        field.setLink(fan, outlet);
        field.setFan(fan, 300);
        double air0 = field.totalMoles(air);
        double heat0 = field.energy();
        for (int tick = 0; tick < 60; tick++) {
            field.step(DT, GasField.Settings.DEFAULT);
        }
        assertEquals(air0, field.totalMoles(air), air0 * 1.0E-9);
        assertEquals(heat0, field.energy(), heat0 * 1.0E-9);
        double ideal = Math.sqrt(2 * 300 / field.density(intake));
        double speed = field.meanBoundaryVelocity(fan);
        assertTrue(speed > 0.7 * ideal && speed < 1.05 * ideal, "a 300 Pa fan blew at " + speed + " m/s, not near " + ideal);
        assertTrue(field.pressure(outlet) > field.pressure(intake), "the fan didn't raise the pressure at its outlet");
    }

    private static GasField box(int sizeX, int sizeY, int sizeZ) {
        GasField.Builder builder = GasField.builder();
        for (int x = 0; x < sizeX; x++) {
            for (int z = 0; z < sizeZ; z++) {
                for (int y = 0; y < sizeY; y++) {
                    builder.cell(8, y * 2 + 1);
                }
            }
        }
        for (int x = 0; x < sizeX; x++) {
            for (int z = 0; z < sizeZ; z++) {
                for (int y = 0; y < sizeY; y++) {
                    int cell = (x * sizeZ + z) * sizeY + y;
                    if (x + 1 < sizeX) {
                        builder.face(cell, ((x + 1) * sizeZ + z) * sizeY + y, 4, 2);
                    }
                    if (z + 1 < sizeZ) {
                        builder.face(cell, (x * sizeZ + z + 1) * sizeY + y, 4, 2);
                    }
                    if (y + 1 < sizeY) {
                        builder.face(cell, cell + 1, 4, 2);
                    }
                }
            }
        }
        return builder.build();
    }

    private static int index(int x, int y, int z, int sizeZ, int sizeY) {
        return (x * sizeZ + z) * sizeY + y;
    }

    private static double heatHeight(GasField field, double ambient) {
        double weighted = 0;
        double total = 0;
        for (int cell = 0; cell < field.cellCount(); cell++) {
            double extra = field.heatCapacity(cell) * (field.temperature(cell) - ambient);
            weighted += extra * field.height(cell);
            total += extra;
        }
        return weighted / total;
    }

    private static double speciesHeight(GasField field, int species) {
        double weighted = 0;
        double total = 0;
        for (int cell = 0; cell < field.cellCount(); cell++) {
            weighted += field.moles(cell, species) * field.height(cell);
            total += field.moles(cell, species);
        }
        return weighted / total;
    }

    @Test
    void advectionCarriesAStreamDownADuct() {
        double off = ductSpeed(0);
        double on = ductSpeed(1);
        assertTrue(on > 2 * Math.max(off, 0.01), "the far end of the duct moves at " + on + " m/s with advection, " + off + " without");
    }

    @Test
    void advectionStaysBounded() {
        GasField gas = duct(20);
        gas.push(5, 8);
        double highest = 8;
        GasField.Settings still = frictionless();
        for (int tick = 0; tick < 40; tick++) {
            gas.step(0.05, still);
            for (int face = 0; face < gas.faceCount(); face++) {
                assertTrue(Math.abs(gas.velocity(face)) <= highest * 1.5, "face " + face + " reached " + gas.velocity(face) + " m/s");
            }
        }
    }

    @Test
    void advectionKeepsMolesAndHeat() {
        GasField gas = duct(20);
        double moles = gas.totalMoles(0);
        double energy = gas.energy();
        for (int tick = 0; tick < 100; tick++) {
            gas.push(3, 10);
            gas.step(0.05, GasField.Settings.DEFAULT);
        }
        assertEquals(moles, gas.totalMoles(0), 1.0E-6 * moles);
        assertEquals(energy, gas.energy(), 1.0E-6 * energy);
    }

    @Test
    void mixedCellsAtRestStayStill() {
        GasField gas = graded();
        gas.fill(new double[]{AIR_MOLES * 2 * 4 * 4 + AIR_MOLES * 3 * 8}, 293, 9.81);
        for (int tick = 0; tick < 200; tick++) {
            gas.step(DT, GasField.Settings.DEFAULT);
        }
        for (int face = 0; face < gas.faceCount(); face++) {
            assertTrue(Math.abs(gas.velocity(face)) < 0.02, "face " + face + " moves at " + gas.velocity(face) + " m/s");
        }
    }

    @Test
    void mixedCellsKeepMolesAndHeatAndStayBounded() {
        GasField gas = graded();
        gas.fill(new double[]{AIR_MOLES * 2 * 4 * 4 + AIR_MOLES * 3 * 8}, 293, 0);
        double moles = gas.totalMoles(0);
        double energy = gas.energy();
        GasField.Settings still = frictionless();
        for (int tick = 0; tick < 100; tick++) {
            gas.push(1, 10);
            gas.step(DT, still);
            for (int face = 0; face < gas.faceCount(); face++) {
                assertTrue(Math.abs(gas.velocity(face)) <= 15, "face " + face + " reached " + gas.velocity(face) + " m/s");
            }
        }
        assertEquals(moles, gas.totalMoles(0), 1.0E-6 * moles);
        assertEquals(energy, gas.energy(), 1.0E-6 * energy);
    }

    @Test
    void streamCrossesASizeChange() {
        GasField gas = graded();
        gas.fill(new double[]{AIR_MOLES * 2 * 4 * 4 + AIR_MOLES * 3 * 8}, 293, 0);
        double pressure = gas.pressure(0);
        for (int column = 0; column < 4; column++) {
            int inlet = gas.addBoundary(column, 4, 2, 0);
            gas.setReservoir(inlet, pressure + 200, 293, new double[]{1});
            int outlet = gas.addBoundary(19 + 12 + column, 4, 2, 0);
            gas.setReservoir(outlet, pressure - 200, 293, new double[]{1});
        }
        GasField.Settings d = GasField.Settings.DEFAULT;
        GasField.Settings settings = new GasField.Settings(0, d.drag(), d.maxSubsteps(), d.courant(), d.outflowLimit(), d.gamma(), d.bulkViscosity(), d.eddyViscosity(), d.advection());
        for (int tick = 0; tick < 400; tick++) {
            gas.step(DT, settings);
        }
        double fine = 0;
        for (int column = 0; column < 4; column++) {
            fine += gas.meanVelocity(faceBetween(gas, 4 + column, 8 + column)) * 4;
        }
        double coarse = gas.meanVelocity(faceBetween(gas, 16, 17)) * 16;
        assertTrue(coarse > 8, "the coarse cells carry " + coarse + " m³/s");
        assertEquals(fine, coarse, 0.1 * fine, "the flow changes across the size change");
    }

    private static int faceBetween(GasField gas, int a, int b) {
        for (int face = 0; face < gas.faceCount(); face++) {
            if (gas.faceA(face) == a && gas.faceB(face) == b) {
                return face;
            }
        }
        throw new IllegalArgumentException("no face from " + a + " to " + b);
    }

    /**
     * A 4 m square duct along x, with four rows of four 2 m cells (0 to 15), three 4 m cells (16 to 18), then four more
     * rows of 2 m cells (19 to 34).
     */
    private static GasField graded() {
        GasField.Builder builder = GasField.builder().weighByArea();
        for (int cell = 0; cell < 16; cell++) {
            builder.cell(8, (cell & 3) >> 1 == 0 ? 1 : 3);
        }
        for (int cell = 0; cell < 3; cell++) {
            builder.cell(64, 2);
        }
        for (int cell = 0; cell < 16; cell++) {
            builder.cell(8, (cell & 3) >> 1 == 0 ? 1 : 3);
        }
        IntArrayList from = new IntArrayList();
        IntArrayList to = new IntArrayList();
        for (int start : new int[]{0, 19}) {
            for (int row = 0; row < 4; row++) {
                int first = start + row * 4;
                join(builder, from, to, first, first + 1, 4, 2);
                join(builder, from, to, first + 2, first + 3, 4, 2);
                join(builder, from, to, first, first + 2, 4, 2);
                join(builder, from, to, first + 1, first + 3, 4, 2);
                if (row < 3) {
                    for (int column = 0; column < 4; column++) {
                        join(builder, from, to, first + column, first + 4 + column, 4, 2);
                    }
                }
            }
        }
        for (int column = 0; column < 4; column++) {
            join(builder, from, to, 12 + column, 16, 4, 3);
            join(builder, from, to, 18, 19 + column, 4, 3);
        }
        join(builder, from, to, 16, 17, 16, 4);
        join(builder, from, to, 17, 18, 16, 4);
        for (int first = 0; first < from.size(); first++) {
            for (int second = 0; second < from.size(); second++) {
                if (to.getInt(first) == from.getInt(second) && alongDuct(from.getInt(first), to.getInt(first)) && alongDuct(from.getInt(second), to.getInt(second))) {
                    builder.line(first, second, 3);
                }
            }
        }
        GasField gas = builder.build();
        gas.addSpecies(0.029, 20.8);
        return gas;
    }

    private static boolean alongDuct(int a, int b) {
        return b - a >= 4 || b == 16 || a >= 16 && a <= 18;
    }

    private static void join(GasField.Builder builder, IntArrayList from, IntArrayList to, int a, int b, double area, double distance) {
        builder.face(a, b, area, distance);
        from.add(a);
        to.add(b);
    }

    private static double ductSpeed(double advection) {
        GasField.Settings d = GasField.Settings.DEFAULT;
        GasField.Settings settings = new GasField.Settings(d.gravity(), 2, d.maxSubsteps(), d.courant(), d.outflowLimit(), d.gamma(), 3, d.eddyViscosity(), advection);
        GasField gas = duct(24);
        int outlet = gas.addBoundary(23, 4, 2, 0);
        gas.setReservoir(outlet, gas.pressure(23), gas.temperature(23), new double[]{1});
        gas.setBoundaryLine(outlet, 22, -1, 1);
        double fastest = 0;
        for (int tick = 0; tick < 120; tick++) {
            gas.push(2, 10);
            gas.step(0.05, settings);
            fastest = Math.max(fastest, Math.abs(gas.meanVelocity(18)));
        }
        return fastest;
    }

    private static GasField.Settings frictionless() {
        GasField.Settings d = GasField.Settings.DEFAULT;
        return new GasField.Settings(0, 0, d.maxSubsteps(), d.courant(), d.outflowLimit(), d.gamma(), d.bulkViscosity(), 0, 1);
    }

    /**
     * A straight row of 2 m cells of still air, with its faces in line.
     */
    private static GasField duct(int cells) {
        GasField.Builder builder = GasField.builder();
        for (int cell = 0; cell < cells; cell++) {
            builder.cell(8, 0);
        }
        for (int face = 0; face + 1 < cells; face++) {
            builder.face(face, face + 1, 4, 2);
        }
        for (int face = 0; face + 2 < cells; face++) {
            builder.line(face, face + 1, 2);
        }
        GasField gas = builder.build();
        gas.addSpecies(0.029, 20.8);
        for (int cell = 0; cell < cells; cell++) {
            gas.setMoles(cell, 0, 320);
            gas.setTemperature(cell, 293.15);
        }
        return gas;
    }
}
