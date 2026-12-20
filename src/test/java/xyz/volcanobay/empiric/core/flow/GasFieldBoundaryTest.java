package xyz.volcanobay.empiric.core.flow;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GasFieldBoundaryTest {

    private static final double DT = 0.05;
    private static final double AIR = 0.029;
    private static final double CV = 20.8;
    private static final double KELVIN = 293;
    private static final double ATMOSPHERE = 101325;

    private static GasField cell(double volume, double pressure) {
        GasField.Builder builder = GasField.builder();
        builder.cell(volume, 1);
        GasField field = builder.build();
        field.addSpecies(AIR, CV);
        field.fill(new double[]{pressure * volume / (GasField.R * KELVIN)}, KELVIN, 0);
        return field;
    }

    private static double mass(GasField field) {
        return field.moles(0) * AIR;
    }

    @Test
    void chokedFlowToVacuumMatchesTheOrificeFormula() {
        GasField field = cell(100, ATMOSPHERE);
        double area = 0.01;
        int hole = field.addBoundary(0, area, 1, 0);
        field.setReservoir(hole, 0, KELVIN, new double[]{1});
        for (int tick = 0; tick < 3; tick++) {
            field.step(DT, GasField.Settings.DEFAULT);
        }
        double before = mass(field);
        double density = field.density(0);
        double sound = Math.sqrt(1.4 * GasField.R * field.temperature(0) / AIR);
        field.step(DT, GasField.Settings.DEFAULT);
        double rate = (before - mass(field)) / DT;
        double expected = area * density * sound * 0.5787;
        assertEquals(expected, rate, 0.15 * expected, "choked mass flow");
        assertTrue(field.crossed(hole, 0) > 0, "the gas that left wasn't counted");
    }

    @Test
    void smallSpaceFillsWithoutOvershoot() {
        GasField field = cell(8, 2 * ATMOSPHERE);
        int pipe = field.addBoundary(0, 0.25, 1, 0);
        double ghostVolume = 0.5;
        field.setGhost(pipe, new double[]{ATMOSPHERE * ghostVolume / (GasField.R * KELVIN)}, KELVIN, ghostVolume);
        double totalMoles = field.moles(0) + field.ghostMoles(pipe, 0);
        double totalHeat = field.energy() + field.ghostMoles(pipe, 0) * CV * field.ghostTemperature(pipe);
        double highest = 0;
        for (int tick = 0; tick < 200; tick++) {
            field.step(DT, GasField.Settings.DEFAULT);
            highest = Math.max(highest, field.ghostPressure(pipe));
        }
        double cellPressure = field.pressure(0);
        double ghostPressure = field.ghostPressure(pipe);
        assertEquals(cellPressure, ghostPressure, 0.01 * cellPressure, "the space and the cell didn't settle at one pressure");
        assertTrue(highest < ghostPressure * 1.15, "the space rang up to " + highest + " Pa before settling at " + ghostPressure);
        double moles = field.moles(0) + field.ghostMoles(pipe, 0);
        double heat = field.energy() + field.ghostMoles(pipe, 0) * CV * field.ghostTemperature(pipe);
        assertEquals(totalMoles, moles, 1.0E-9 * totalMoles, "moles across the boundary");
        assertEquals(totalHeat, heat, 1.0E-9 * totalHeat, "heat across the boundary");
    }

    @Test
    void fanHoldsAPressureDifference() {
        GasField field = cell(8, ATMOSPHERE);
        int fan = field.addBoundary(0, 0.05, 1, 0);
        field.setReservoir(fan, ATMOSPHERE, KELVIN, new double[]{1});
        field.setFan(fan, 500);
        for (int tick = 0; tick < 400; tick++) {
            field.step(DT, GasField.Settings.DEFAULT);
        }
        assertEquals(ATMOSPHERE - 500, field.pressure(0), 50, "the fan didn't hold the cell 500 Pa under the outside");
    }

    @Test
    void slowLeakFollowsBernoulli() {
        GasField field = cell(1000, ATMOSPHERE + 200);
        double area = 0.001;
        int hole = field.addBoundary(0, area, 1, 0);
        field.setReservoir(hole, ATMOSPHERE, KELVIN, new double[]{1});
        for (int tick = 0; tick < 20; tick++) {
            field.step(DT, GasField.Settings.DEFAULT);
        }
        double difference = field.pressure(0) - ATMOSPHERE;
        double expected = Math.sqrt(2 * difference / field.density(0));
        assertEquals(expected, field.boundaryVelocity(hole), 0.1 * expected, "the leak's speed for a " + difference + " Pa difference");
    }
}
