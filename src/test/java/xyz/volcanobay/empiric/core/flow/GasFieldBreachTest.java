package xyz.volcanobay.empiric.core.flow;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A room at 2 atm vents through a 1 m² hole into a small cell of open air with five open sides. It used to ring for
 * good at ±200 m/s, from a substep count that saw each open side alone rather than the cell's stiffness as a whole.
 */
class GasFieldBreachTest {

    private static final double KELVIN = 293;
    private static final double ATMOSPHERE = 101325;

    @Test
    void breachVentsAndSettles() {
        GasField.Builder builder = GasField.builder();
        int room = builder.cell(216, 3);
        int out = builder.cell(8, 7);
        builder.face(room, out, 1, 2);
        GasField field = builder.build();
        field.addSpecies(0.029, 20.8);
        field.fill(new double[]{ATMOSPHERE * 224 / (GasField.R * KELVIN)}, KELVIN, 0);
        field.setMoles(room, 0, 2 * ATMOSPHERE * 216 / (GasField.R * KELVIN));
        for (int i = 0; i < 5; i++) {
            int edge = field.addBoundary(out, 4, 2, 0);
            field.setReservoir(edge, field.pressure(out), KELVIN, new double[]{1});
        }
        double lowest = Double.POSITIVE_INFINITY;
        double lateSwing = 0;
        double lateSpeed = 0;
        for (int tick = 0; tick < 200; tick++) {
            field.step(0.05, GasField.Settings.DEFAULT);
            double over = field.pressure(room) - ATMOSPHERE;
            lowest = Math.min(lowest, over);
            if (tick >= 100) {
                lateSwing = Math.max(lateSwing, Math.abs(over));
                lateSpeed = Math.max(lateSpeed, Math.abs(field.velocity(0)));
            }
        }
        assertTrue(lowest > -0.02 * ATMOSPHERE, "the room overshot to " + lowest + " Pa under the open air");
        assertTrue(lateSwing < 300, "the room still swings " + lateSwing + " Pa after 5 s");
        assertTrue(lateSpeed < 5, "the hole still rings at " + lateSpeed + " m/s after 5 s");
    }
}
