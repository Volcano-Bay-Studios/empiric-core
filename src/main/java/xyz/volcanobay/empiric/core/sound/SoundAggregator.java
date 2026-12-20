package xyz.volcanobay.empiric.core.sound;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.function.LongConsumer;

/**
 * Combines many sound emitters into one voice per group, such as every leak in a room.
 *
 * <p>Unrelated noise sources add by power, so a group's gain is the square root of the summed squared gains. Its
 * position and inputs are averages weighted by each emitter's power, so loud emitters count for more. A group with no
 * emitters stays silent for a few updates before it is removed, so a brief gap doesn't restart its voice.
 *
 * <p>Call {@link #begin}, then {@link #add} for each emitter, then {@link #end}. Not thread safe.
 */
public final class SoundAggregator {

    private final int inputCount;
    private final int graceUpdates;
    private final Map<Long, Group> groups = new HashMap<>();
    private final Collection<Group> view = Collections.unmodifiableCollection(groups.values());

    /**
     * @param inputCount   how many input values each emitter supplies
     * @param graceUpdates how many updates an empty group survives
     */
    public SoundAggregator(int inputCount, int graceUpdates) {
        this.inputCount = inputCount;
        this.graceUpdates = graceUpdates;
    }

    /** Starts a new update. */
    public void begin() {
        for (Group group : groups.values()) {
            group.reset();
        }
    }

    /**
     * Adds one emitter. An emitter with no gain is ignored.
     *
     * @param inputs exactly the input count given to the constructor
     */
    public void add(long key, double x, double y, double z, float gain, float... inputs) {
        if (inputs.length != inputCount) {
            throw new IllegalArgumentException("Expected " + inputCount + " inputs but got " + inputs.length);
        }
        if (!(gain > 0)) {
            return;
        }
        Group group = groups.get(key);
        if (group == null) {
            group = new Group(key, inputCount);
            groups.put(key, group);
        }
        double power = gain * gain;
        group.power += power;
        group.sumX += x * power;
        group.sumY += y * power;
        group.sumZ += z * power;
        for (int i = 0; i < inputCount; i++) {
            group.sums[i] += inputs[i] * power;
        }
    }

    /**
     * Finishes the update and resolves every group.
     *
     * @param removed receives the key of each group that expired
     */
    public void end(LongConsumer removed) {
        Iterator<Group> iterator = groups.values().iterator();
        while (iterator.hasNext()) {
            Group group = iterator.next();
            if (group.power > 0) {
                group.resolve();
            } else {
                group.gain = 0;
                group.missed++;
                if (group.missed > graceUpdates) {
                    iterator.remove();
                    removed.accept(group.key);
                }
            }
        }
    }

    /** The live groups. Valid until the next {@link #end}. */
    public Collection<Group> groups() {
        return view;
    }

    /** One combined emitter. */
    public static final class Group {

        private final long key;
        private final double[] sums;
        private final float[] inputs;
        private double power;
        private double sumX;
        private double sumY;
        private double sumZ;
        private double x;
        private double y;
        private double z;
        private float gain;
        private int missed;

        private Group(long key, int inputCount) {
            this.key = key;
            this.sums = new double[inputCount];
            this.inputs = new float[inputCount];
        }

        private void reset() {
            power = 0;
            sumX = 0;
            sumY = 0;
            sumZ = 0;
            for (int i = 0; i < sums.length; i++) {
                sums[i] = 0;
            }
        }

        private void resolve() {
            x = sumX / power;
            y = sumY / power;
            z = sumZ / power;
            gain = (float) Math.sqrt(power);
            missed = 0;
            for (int i = 0; i < sums.length; i++) {
                inputs[i] = (float) (sums[i] / power);
            }
        }

        public long key() {
            return key;
        }

        public double x() {
            return x;
        }

        public double y() {
            return y;
        }

        public double z() {
            return z;
        }

        /** The combined gain, or 0 while the group has no emitters. */
        public float gain() {
            return gain;
        }

        /** The averaged value of one input. */
        public float input(int index) {
            return inputs[index];
        }
    }
}
