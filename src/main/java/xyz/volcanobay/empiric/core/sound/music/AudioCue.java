package xyz.volcanobay.empiric.core.sound.music;

/**
 * A stretch of a recording that plays on a track at its own speed. Every time is a sample position on the playback
 * timeline, so the recording stays in place however late the cue arrives. Before {@code origin} and past the end of the
 * recording it plays silence.
 *
 * @param owner who started it, so stopping one piece of music leaves another's audio playing
 * @param channel the id of the track it plays on, or {@link MusicSong#MASTER}
 * @param left the recording's left channel
 * @param right the recording's right channel, the same length as {@code left}
 * @param gain how loud it plays, where 1 is the recording's own level
 * @param origin where the recording's first sample falls on the timeline
 * @param start where it starts sounding
 * @param end where it stops sounding
 * @param fadeInFrom where its fade in begins, usually the start of its placement
 * @param fadeInTo where its fade in reaches full volume, or {@code fadeInFrom} for no fade
 * @param fadeOutFrom where its fade out begins, or {@code fadeOutTo} for no fade
 * @param fadeOutTo where its fade out reaches silence, usually the end of its placement
 */
public record AudioCue(Object owner, String channel, float[] left, float[] right, float gain, long origin, long start, long end,
                       long fadeInFrom, long fadeInTo, long fadeOutFrom, long fadeOutTo) {

    /** How many samples a cue takes to fade in or out where it starts, stops or is cut off, so it doesn't click. */
    public static final int DECLICK = 96;

    /** How loud it plays at a timeline position, counting its fades and the short fades at its start and end. */
    public float gainAt(long sample) {
        if (sample < start || sample >= end) {
            return 0;
        }
        double level = gain;
        if (fadeInTo > fadeInFrom) {
            level *= clamp((sample - fadeInFrom) / (double) (fadeInTo - fadeInFrom));
        }
        if (fadeOutTo > fadeOutFrom) {
            level *= clamp((fadeOutTo - sample) / (double) (fadeOutTo - fadeOutFrom));
        }
        level *= Math.min(1, Math.min((sample - start + 1) / (double) DECLICK, (end - sample) / (double) DECLICK));
        return (float) level;
    }

    private static double clamp(double value) {
        return Math.max(0, Math.min(1, value));
    }
}
