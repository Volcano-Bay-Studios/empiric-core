package xyz.volcanobay.empiric.core.sound;

/**
 * The running state of one node in one voice. Implement this and register a {@link SoundNodeType} to add a node.
 *
 * <p>To keep sounds deterministic, a node must use only its inputs, its parameters and the {@link SoundRandom} it was
 * given. Its output must not depend on how samples are split across calls. {@link #process} runs on the audio thread
 * and must not allocate.
 */
public abstract class SoundNode {

    /**
     * Processes {@code count} samples.
     *
     * @param in one buffer per declared input, in declared order. Never write to these.
     * @param out one buffer per declared output, in declared order
     * @param count the number of samples, from 1 to {@link SoundFormat#BLOCK_SIZE}
     */
    public abstract void process(float[][] in, float[][] out, int count);

    /**
     * How many samples this node has been finished for, as of the end of the last {@link #process} call. A voice ends
     * once every envelope on its gate reports more than zero. Only envelopes need to override this.
     */
    public int idleSamples() {
        return 0;
    }
}
