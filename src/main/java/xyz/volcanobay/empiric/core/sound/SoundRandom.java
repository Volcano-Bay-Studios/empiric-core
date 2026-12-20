package xyz.volcanobay.empiric.core.sound;

/** A seeded random generator that gives the same sequence on every machine. Not thread-safe. */
public final class SoundRandom {

    private long state;

    public SoundRandom(long seed) {
        this.state = seed;
    }

    /** A generator for one node of a voice. Different paths give unrelated sequences for the same seed. */
    public static SoundRandom forNode(long seed, String path) {
        return new SoundRandom(seed ^ (path.hashCode() * 0x9E3779B97F4A7C15L));
    }

    public long nextLong() {
        state += 0x9E3779B97F4A7C15L;
        long mixed = state;
        mixed = (mixed ^ (mixed >>> 30)) * 0xBF58476D1CE4E5B9L;
        mixed = (mixed ^ (mixed >>> 27)) * 0x94D049BB133111EBL;
        return mixed ^ (mixed >>> 31);
    }

    /** A value from 0 (inclusive) to 1 (exclusive). */
    public float nextFloat() {
        return (nextLong() >>> 40) * 0x1p-24f;
    }

    /** A value from -1 (inclusive) to 1 (exclusive). */
    public float nextBipolar() {
        return nextFloat() * 2 - 1;
    }
}
