package xyz.volcanobay.empiric.core.sound;

import java.util.Arrays;

/**
 * One playing instance of a definition. Create and control voices through a {@link SoundEngine}. Each voice owns all of
 * its state, so separate voices can render on separate threads.
 */
public final class SoundVoice {

    private static final int STOP_FADE_SAMPLES = 240;

    private final SoundDefinition definition;
    private final long seed;
    private final float[][] wires;
    private final SoundNode[] nodes;
    private final float[][][] nodeInputs;
    private final float[][][] nodeOutputs;
    private final SoundNode[] gatedNodes;
    private final float[] values;
    private final float[] targets;
    private final float[] steps;
    private final int[] remaining;
    private final float[] output;
    private float gate = 1;
    private long position;
    private int fade = -1;
    private boolean finished;
    private boolean faulted;

    SoundVoice(SoundDefinition definition, long seed) {
        this.definition = definition;
        this.seed = seed;
        wires = new float[definition.wireCount][SoundFormat.BLOCK_SIZE];
        for (int i = 0; i < definition.constants.length; i++) {
            Arrays.fill(wires[definition.constantWires[i]], definition.constants[i]);
        }
        int count = definition.nodes.length;
        nodes = new SoundNode[count];
        nodeInputs = new float[count][][];
        nodeOutputs = new float[count][][];
        int gatedCount = 0;
        for (SoundDefinition.CompiledNode node : definition.nodes) {
            if (node.gated()) {
                gatedCount++;
            }
        }
        gatedNodes = new SoundNode[gatedCount];
        int gatedIndex = 0;
        for (int i = 0; i < count; i++) {
            SoundDefinition.CompiledNode node = definition.nodes[i];
            nodes[i] = node.type().create(node.params(), SoundRandom.forNode(seed, node.path()));
            nodeInputs[i] = wiresOf(node.inputs());
            nodeOutputs[i] = wiresOf(node.outputs());
            if (node.gated()) {
                gatedNodes[gatedIndex++] = nodes[i];
            }
        }
        int inputs = definition.inputCount();
        values = new float[inputs];
        targets = new float[inputs];
        steps = new float[inputs];
        remaining = new int[inputs];
        for (int i = 0; i < inputs; i++) {
            values[i] = definition.input(i).defaultValue();
            targets[i] = values[i];
        }
        output = wires[definition.outputWire];
    }

    private float[][] wiresOf(int[] indices) {
        float[][] buffers = new float[indices.length][];
        for (int i = 0; i < indices.length; i++) {
            buffers[i] = wires[indices[i]];
        }
        return buffers;
    }

    public SoundDefinition definition() {
        return definition;
    }

    public long seed() {
        return seed;
    }

    /** Samples rendered so far. */
    public long position() {
        return position;
    }

    public boolean isFinished() {
        return finished;
    }

    /** Whether the voice was killed for producing an invalid sample. */
    public boolean isFaulted() {
        return faulted;
    }

    /** The value an input is at right now, including any smoothing in progress. */
    public float inputValue(int index) {
        return values[index];
    }

    void setInput(int index, float value) {
        if (Float.isNaN(value)) {
            return;
        }
        SoundInput input = definition.input(index);
        float clamped = input.clamp(value);
        int samples = position == 0 ? 0 : Math.round(input.smoothing() * SoundFormat.SAMPLE_RATE);
        targets[index] = clamped;
        if (samples == 0) {
            values[index] = clamped;
            remaining[index] = 0;
            steps[index] = 0;
            return;
        }
        remaining[index] = samples;
        steps[index] = (clamped - values[index]) / samples;
    }

    void stop() {
        if (gate == 0) {
            return;
        }
        gate = 0;
        if (gatedNodes.length == 0) {
            fade = STOP_FADE_SAMPLES;
        }
    }

    void render(float[] out, int offset, int count) {
        int done = 0;
        while (done < count && !finished) {
            int chunk = Math.min(count - done, SoundFormat.BLOCK_SIZE);
            renderChunk(out, offset + done, chunk);
            done += chunk;
        }
    }

    void skip(int count) {
        int done = 0;
        while (done < count && !finished) {
            int chunk = Math.min(count - done, SoundFormat.BLOCK_SIZE);
            skipChunk(chunk);
            done += chunk;
        }
    }

    private void skipChunk(int count) {
        Arrays.fill(wires[0], 0, count, gate);
        for (int i = 0; i < values.length; i++) {
            fillInput(i, wires[i + 1], count);
        }
        for (int i = 0; i < nodes.length; i++) {
            if (definition.nodes[i].gated()) {
                nodes[i].process(nodeInputs[i], nodeOutputs[i], count);
            }
        }
        audibleSamples(count);
        if (fade >= 0) {
            fade -= count;
            if (fade <= 0) {
                finished = true;
            }
        }
        position += count;
    }

    void kill() {
        finished = true;
    }

    private void renderChunk(float[] out, int offset, int count) {
        Arrays.fill(wires[0], 0, count, gate);
        for (int i = 0; i < values.length; i++) {
            fillInput(i, wires[i + 1], count);
        }
        for (int i = 0; i < nodes.length; i++) {
            nodes[i].process(nodeInputs[i], nodeOutputs[i], count);
        }
        int audible = audibleSamples(count);
        for (int i = 0; i < audible; i++) {
            float sample = output[i];
            if (!Float.isFinite(sample)) {
                faulted = true;
                finished = true;
                return;
            }
            if (fade >= 0) {
                if (fade == 0) {
                    finished = true;
                    return;
                }
                sample *= (float) fade / STOP_FADE_SAMPLES;
                fade--;
            }
            out[offset + i] += Math.max(-1, Math.min(1, sample));
        }
        position += count;
    }

    private int audibleSamples(int count) {
        if (gatedNodes.length == 0) {
            return count;
        }
        int idle = Integer.MAX_VALUE;
        for (SoundNode node : gatedNodes) {
            idle = Math.min(idle, node.idleSamples());
        }
        if (idle == 0) {
            return count;
        }
        long end = (long) count - idle + definition.tailSamples;
        if (end > count) {
            return count;
        }
        finished = true;
        return (int) Math.max(0, end);
    }

    private void fillInput(int index, float[] wire, int count) {
        int ramp = Math.min(remaining[index], count);
        float value = values[index];
        float step = steps[index];
        for (int i = 0; i < ramp; i++) {
            value += step;
            wire[i] = value;
        }
        remaining[index] -= ramp;
        if (remaining[index] == 0) {
            value = targets[index];
            if (ramp > 0) {
                wire[ramp - 1] = value;
            }
        }
        values[index] = value;
        Arrays.fill(wire, ramp, count, value);
    }
}
