package xyz.volcanobay.empiric.core.sound.music;

/**
 * Converts between note numbers, frequencies and note names. Note numbers are MIDI numbers, so 60 is middle C (C4), 69
 * is the A at 440 Hz and each step of 1 is a semitone.
 */
public final class Pitch {

    private static final String[] NAMES = {"C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"};
    private static final int[] LETTERS = {9, 11, 0, 2, 4, 5, 7};
    private static final int A4 = 69;
    private static final double A4_HERTZ = 440;

    private Pitch() {
    }

    /** The frequency in hertz of a note number, which can be fractional for detuning. */
    public static double frequency(double note) {
        return A4_HERTZ * StrictMath.pow(2, (note - A4) / 12);
    }

    /** The note number of a frequency in hertz, usually fractional. */
    public static double note(double frequency) {
        return A4 + 12 * StrictMath.log(frequency / A4_HERTZ) / StrictMath.log(2);
    }

    /**
     * Reads a note name such as {@code C4}, {@code F#3} or {@code Bb2}.
     *
     * @throws IllegalArgumentException if it isn't a note name
     */
    public static int parse(String name) {
        if (name.length() < 2) {
            throw new IllegalArgumentException("Not a note name: " + name);
        }
        char letter = Character.toUpperCase(name.charAt(0));
        if (letter < 'A' || letter > 'G') {
            throw new IllegalArgumentException("Not a note name: " + name);
        }
        int semitone = LETTERS[letter - 'A'];
        int index = 1;
        if (name.charAt(index) == '#') {
            semitone++;
            index++;
        } else if (name.charAt(index) == 'b') {
            semitone--;
            index++;
        }
        try {
            return (Integer.parseInt(name.substring(index)) + 1) * 12 + semitone;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Not a note name: " + name);
        }
    }

    /** The name of a note number, using sharps. */
    public static String name(int note) {
        return NAMES[Math.floorMod(note, 12)] + (Math.floorDiv(note, 12) - 1);
    }
}
