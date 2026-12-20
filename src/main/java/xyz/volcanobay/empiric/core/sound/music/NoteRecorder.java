package xyz.volcanobay.empiric.core.sound.music;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Turns keys pressed and released during playback into notes. */
public final class NoteRecorder {

    private static final double SHORTEST = 0.05;

    private final Map<Integer, Held> held = new HashMap<>();

    private record Held(double clipBeat, double songBeat, double velocity) {
    }

    /**
     * Starts a note. Pressing a key that is already held is ignored.
     *
     * @param clipBeat where it lands in the clip
     * @param songBeat where the song is, used to measure how long it is held
     */
    public void press(int pitch, double velocity, double clipBeat, double songBeat) {
        held.putIfAbsent(pitch, new Held(clipBeat, songBeat, velocity));
    }

    /** Finishes a note, returning it, or null if that key wasn't held. */
    public MusicSong.Note release(int pitch, double songBeat) {
        Held note = held.remove(pitch);
        if (note == null) {
            return null;
        }
        return new MusicSong.Note(note.clipBeat(), Math.max(SHORTEST, songBeat - note.songBeat()), pitch, note.velocity());
    }

    /** Finishes every held note. */
    public List<MusicSong.Note> releaseAll(double songBeat) {
        List<MusicSong.Note> notes = new ArrayList<>();
        for (int pitch : new ArrayList<>(held.keySet())) {
            notes.add(release(pitch, songBeat));
        }
        return notes;
    }
}
