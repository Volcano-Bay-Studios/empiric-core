package xyz.volcanobay.empiric.core.sound.music;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Automatic movement for keyframes. A modulator is stored in a keyframe's state name, starting with {@link #PREFIX},
 * and gives a value from 0 to 1. Timed shapes repeat in step with the song. A follower tracks how loud another track is.
 */
public final class Modulators {

    /** Starts the name of a modulator. */
    public static final String PREFIX = "~";
    /** The shape that follows another track's loudness. */
    public static final String FOLLOW = "follow";
    /** The shapes that repeat over a number of beats. */
    public static final List<String> SHAPES = List.of("sine", "triangle", "square", "saw", "random", "drift");

    private static final double TAU = 2 * Math.PI;

    private Modulators() {
    }

    /** Whether a keyframe's state name is a modulator. */
    public static boolean isModulator(String state) {
        return state.startsWith(PREFIX);
    }

    /** The name of a timed modulator. */
    public static String timed(String shape, double beats) {
        return PREFIX + shape + ":" + beats;
    }

    /** The name of a modulator that follows a track's loudness. */
    public static String follower(String trackId) {
        return PREFIX + FOLLOW + ":" + trackId;
    }

    /** The shape of a modulator. */
    public static String shape(String state) {
        int colon = state.indexOf(':');
        return colon < 0 ? state.substring(PREFIX.length()) : state.substring(PREFIX.length(), colon);
    }

    /** The number of beats or followed track id after the shape. */
    public static String argument(String state) {
        int colon = state.indexOf(':');
        return colon < 0 ? "" : state.substring(colon + 1);
    }

    /** Whether a modulator follows a track instead of repeating. */
    public static boolean isFollower(String state) {
        return isModulator(state) && FOLLOW.equals(shape(state));
    }

    /** How many beats one cycle of a timed modulator lasts. */
    public static double beats(String state) {
        try {
            double beats = Double.parseDouble(argument(state));
            return beats > 0 ? beats : 4;
        } catch (NumberFormatException e) {
            return 4;
        }
    }

    /**
     * A timed modulator's value.
     *
     * @param beat the song beat
     * @return a value from 0 to 1
     */
    public static double value(String state, double beat) {
        double position = beat / beats(state);
        double phase = position - Math.floor(position);
        return switch (shape(state)) {
            case "triangle" -> 1 - Math.abs(2 * phase - 1);
            case "square" -> phase < 0.5 ? 1 : 0;
            case "saw" -> phase;
            case "random" -> noise((long) Math.floor(position));
            case "drift" -> {
                long step = (long) Math.floor(position);
                double eased = phase * phase * (3 - 2 * phase);
                yield noise(step) + (noise(step + 1) - noise(step)) * eased;
            }
            default -> 0.5 + 0.5 * Math.sin(TAU * phase);
        };
    }

    private static double noise(long step) {
        long mixed = (step + 0x9E3779B97F4A7C15L) * 0xBF58476D1CE4E5B9L;
        mixed = (mixed ^ mixed >>> 27) * 0x94D049BB133111EBL;
        mixed ^= mixed >>> 31;
        return (mixed >>> 11) / (double) (1L << 53);
    }

    /** Every modulator name in a song that follows a track. */
    public static List<String> followers(MusicSong song) {
        Set<String> names = new LinkedHashSet<>();
        for (MusicSong.Track track : song.tracks()) {
            collect(track, names);
        }
        collect(song.master(), names);
        for (MusicSong.Clip clip : song.clips()) {
            collect(clip.automation(), names);
        }
        return new ArrayList<>(names);
    }

    private static void collect(MusicSong.Track track, Set<String> names) {
        collect(track.automation(), names);
        for (MusicSong.Effect effect : track.effects()) {
            collect(effect.automation(), names);
        }
    }

    private static void collect(List<MusicSong.Automation> entries, Set<String> names) {
        for (MusicSong.Automation entry : entries) {
            if (isFollower(entry.state())) {
                names.add(entry.state());
            }
        }
    }
}
