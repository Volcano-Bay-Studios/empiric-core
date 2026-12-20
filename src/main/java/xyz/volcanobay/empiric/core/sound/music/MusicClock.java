package xyz.volcanobay.empiric.core.sound.music;

import xyz.volcanobay.empiric.core.sound.SoundFormat;

import java.util.Map;
import java.util.TreeMap;

/** Converts beats to sample positions, through any number of tempo changes, without drifting over time. */
public final class MusicClock {

    private final TreeMap<Double, Segment> segments = new TreeMap<>();

    private record Segment(double beat, double sample, double bpm) {

        private double sampleAt(double at) {
            return sample + (at - beat) * 60 * SoundFormat.SAMPLE_RATE / bpm;
        }
    }

    /**
     * @param bpm beats per minute
     * @param start the sample position of beat 0
     */
    public MusicClock(double bpm, long start) {
        checkTempo(bpm);
        segments.put(0.0, new Segment(0, start, bpm));
    }

    private static void checkTempo(double bpm) {
        if (!(bpm > 0) || Double.isInfinite(bpm)) {
            throw new IllegalArgumentException("Tempo must be above 0");
        }
    }

    /** The sample position of a beat, which can be fractional. */
    public long sampleAt(double beat) {
        Map.Entry<Double, Segment> entry = segments.floorEntry(beat);
        Segment segment = entry == null ? segments.firstEntry().getValue() : entry.getValue();
        return Math.round(segment.sampleAt(beat));
    }

    /** The beat at a sample position, which is below 0 before the piece starts. */
    public double beatAt(long sample) {
        Segment found = segments.firstEntry().getValue();
        for (Segment segment : segments.values()) {
            if (segment.sample() <= sample) {
                found = segment;
            }
        }
        return found.beat() + (sample - found.sample()) * found.bpm() / (60.0 * SoundFormat.SAMPLE_RATE);
    }

    /** The beats per minute in force at a beat. */
    public double tempoAt(double beat) {
        Map.Entry<Double, Segment> entry = segments.floorEntry(beat);
        return entry == null ? segments.firstEntry().getValue().bpm() : entry.getValue().bpm();
    }

    /** Changes the tempo from a beat onward, replacing any later changes. */
    public void setTempo(double beat, double bpm) {
        checkTempo(bpm);
        double sample = segments.floorEntry(Math.max(0, beat)).getValue().sampleAt(Math.max(0, beat));
        segments.tailMap(beat, true).clear();
        segments.put(Math.max(0, beat), new Segment(Math.max(0, beat), sample, bpm));
    }
}
