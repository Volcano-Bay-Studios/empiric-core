package xyz.volcanobay.empiric.core.flow;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class GasFieldDraftTest {

    private static final int CELLS = 12;
    private static final double PRESSURE = 101325;
    private static final double KELVIN = 293.15;

    @Test
    void openEdgesDontKeepADraftGoing() {
        GasField.Builder builder = GasField.builder();
        for (int cell = 0; cell < CELLS; cell++) {
            builder.cell(8, 0);
        }
        for (int face = 0; face < CELLS - 1; face++) {
            builder.face(face, face + 1, 4, 2);
        }
        for (int face = 0; face < CELLS - 2; face++) {
            builder.line(face, face + 1, 2);
        }
        GasField field = builder.build();
        field.addSpecies(0.029, 20.8);
        for (int cell = 0; cell < CELLS; cell++) {
            field.setMoles(cell, 0, PRESSURE * 8 / (GasField.R * KELVIN));
            field.setTemperature(cell, KELVIN);
        }
        int in = field.addBoundary(0, 4, 2, 0);
        int out = field.addBoundary(CELLS - 1, 4, 2, 0);
        for (int id : new int[]{in, out}) {
            field.setBoundaryFree(id, true);
            field.setReservoir(id, PRESSURE, KELVIN, new double[]{1});
        }
        field.setBoundaryLine(in, 0, -1, -1);
        field.setBoundaryLine(out, CELLS - 2, -1, 1);
        for (int face = 0; face < CELLS - 1; face++) {
            field.setVelocity(face, 10);
        }
        field.setBoundaryVelocity(in, -10);
        field.setBoundaryVelocity(out, 10);
        GasField.Settings settings = new GasField.Settings(0, 0, 24, 1.0, 0.5, 1.4, 0.15, 0.1, 1);
        for (int step = 0; step < 200; step++) {
            field.step(0.05, settings);
        }
        double left = field.velocity(CELLS / 2);
        assertTrue(Math.abs(left) < 5, "a 10 m/s draft through open edges is still " + left + " m/s after 10 s with no drag");
    }
}
