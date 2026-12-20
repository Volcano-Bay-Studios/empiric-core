package xyz.volcanobay.empiric.core.sound.music;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A set of notes within an octave. Picking notes by their place in a scale, called a degree, keeps a melody in key.
 * Degree 0 is the root, and degrees past the end or below 0 carry on into other octaves.
 */
public final class Scale {

    public static final Scale MAJOR = of(0, 2, 4, 5, 7, 9, 11);
    public static final Scale MINOR = of(0, 2, 3, 5, 7, 8, 10);
    public static final Scale HARMONIC_MINOR = of(0, 2, 3, 5, 7, 8, 11);
    public static final Scale DORIAN = of(0, 2, 3, 5, 7, 9, 10);
    public static final Scale PHRYGIAN = of(0, 1, 3, 5, 7, 8, 10);
    public static final Scale LYDIAN = of(0, 2, 4, 6, 7, 9, 11);
    public static final Scale MIXOLYDIAN = of(0, 2, 4, 5, 7, 9, 10);
    public static final Scale MAJOR_PENTATONIC = of(0, 2, 4, 7, 9);
    public static final Scale MINOR_PENTATONIC = of(0, 3, 5, 7, 10);

    private static final Map<String, Scale> NAMED = new LinkedHashMap<>();

    static {
        NAMED.put("major", MAJOR);
        NAMED.put("minor", MINOR);
        NAMED.put("harmonic_minor", HARMONIC_MINOR);
        NAMED.put("dorian", DORIAN);
        NAMED.put("phrygian", PHRYGIAN);
        NAMED.put("lydian", LYDIAN);
        NAMED.put("mixolydian", MIXOLYDIAN);
        NAMED.put("major_pentatonic", MAJOR_PENTATONIC);
        NAMED.put("minor_pentatonic", MINOR_PENTATONIC);
    }

    private final int[] steps;

    private Scale(int[] steps) {
        this.steps = steps;
    }

    /**
     * A scale from its semitones above the root.
     *
     * @param steps ascending values from 0 to 11, starting at 0
     * @throws IllegalArgumentException if they aren't
     */
    public static Scale of(int... steps) {
        if (steps.length == 0 || steps[0] != 0 || steps[steps.length - 1] > 11) {
            throw new IllegalArgumentException("A scale needs ascending steps from 0 to 11");
        }
        for (int i = 1; i < steps.length; i++) {
            if (steps[i] <= steps[i - 1]) {
                throw new IllegalArgumentException("A scale needs ascending steps from 0 to 11");
            }
        }
        return new Scale(steps.clone());
    }

    /** Finds a scale by the name music files use, such as {@code minor}, or returns null. */
    public static Scale named(String name) {
        return NAMED.get(name);
    }

    /** The names music files can use. */
    public static Set<String> names() {
        return Collections.unmodifiableSet(NAMED.keySet());
    }

    /** How many notes the scale has per octave. */
    public int size() {
        return steps.length;
    }

    /** The note number of a degree of this scale on a root note. */
    public int note(int root, int degree) {
        return root + Math.floorDiv(degree, steps.length) * 12 + steps[Math.floorMod(degree, steps.length)];
    }

    /** A chord built on a degree by stacking every other scale note, so a size of 3 is a triad. */
    public List<Integer> chord(int root, int degree, int size) {
        List<Integer> notes = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            notes.add(note(root, degree + i * 2));
        }
        return notes;
    }

    /** The scale note closest to any note, choosing the lower one on a tie. */
    public int snap(int root, int note) {
        int octave = Math.floorDiv(note - root, 12);
        int best = root + octave * 12;
        for (int degree = 0; degree <= steps.length; degree++) {
            int candidate = note(root + octave * 12, degree);
            if (Math.abs(candidate - note) < Math.abs(best - note)) {
                best = candidate;
            }
        }
        return best;
    }
}
