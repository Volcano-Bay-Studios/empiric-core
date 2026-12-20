package xyz.volcanobay.empiric.core.sound.music;

import xyz.volcanobay.empiric.core.data.DataException;
import xyz.volcanobay.empiric.core.data.value.DataObject;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads and writes standard MIDI files, the common format music programs use to exchange notes and timing. MIDI holds no
 * sound, so imported tracks all start on one instrument.
 */
public final class MidiSongFile {

    private static final int EXPORT_TICKS_PER_BEAT = 480;
    private static final int MAX_NOTES = 200_000;
    private static final int DRUM_CHANNEL = 9;
    private static final int CHANNELS = 16;
    private static final double DEFAULT_BPM = 120;
    private static final double MICROS_PER_MINUTE = 60_000_000;

    private MidiSongFile() {
    }

    /**
     * An imported song.
     *
     * @param song the song, with one track and clip per MIDI part
     * @param warnings what the song couldn't keep from the file
     */
    public record Import(MusicSong song, List<String> warnings) {
    }

    private record RawNote(long start, long end, int pitch, int velocity) {
    }

    private static final class Part {

        private final List<RawNote> notes = new ArrayList<>();
        private final long[][] open = new long[128][];
        private String name = "";
    }

    private static final class Reader {

        private final byte[] data;
        private int at;

        private Reader(byte[] data) {
            this.data = data;
        }

        private int u8() {
            if (at >= data.length) {
                throw new DataException("The MIDI file ends too early");
            }
            return data[at++] & 0xFF;
        }

        private int u16() {
            return u8() << 8 | u8();
        }

        private long u32() {
            return (long) u16() << 16 | u16();
        }

        private int variable() {
            int value = 0;
            for (int i = 0; i < 4; i++) {
                int next = u8();
                value = value << 7 | next & 0x7F;
                if ((next & 0x80) == 0) {
                    return value;
                }
            }
            throw new DataException("The MIDI file has a bad length value");
        }

        private void skip(long count) {
            if (count < 0 || count > data.length - at) {
                throw new DataException("The MIDI file ends too early");
            }
            at += (int) count;
        }

        private String text(int count) {
            int start = at;
            skip(count);
            return new String(data, start, count, StandardCharsets.UTF_8).trim();
        }

        private String tag() {
            return text(4);
        }
    }

    /**
     * Reads a MIDI file into a song.
     *
     * @param sound the instrument every track starts on
     * @throws DataException if it isn't a MIDI file that can be read
     */
    public static Import read(byte[] file, String sound) {
        Reader reader = new Reader(file);
        if (file.length < 14 || !reader.tag().equals("MThd")) {
            throw new DataException("This isn't a MIDI file");
        }
        long headerLength = reader.u32();
        if (headerLength < 6) {
            throw new DataException("The MIDI file has a bad header");
        }
        int format = reader.u16();
        int trackCount = reader.u16();
        int division = reader.u16();
        reader.skip(headerLength - 6);
        if (format > 2) {
            throw new DataException("Unknown MIDI format " + format);
        }
        if ((division & 0x8000) != 0 || division == 0) {
            throw new DataException("MIDI files timed in frames aren't supported");
        }
        Map<Integer, Part> parts = new LinkedHashMap<>();
        Timing timing = new Timing();
        for (int i = 0; i < trackCount && reader.at < file.length; i++) {
            String tag = reader.tag();
            long length = reader.u32();
            if (!tag.equals("MTrk")) {
                reader.skip(length);
                continue;
            }
            if (length > file.length - reader.at) {
                throw new DataException("The MIDI file ends too early");
            }
            readTrack(reader, reader.at + (int) length, i, parts, timing);
        }
        return build(parts, timing, division, sound);
    }

    private static final class Timing {

        private double bpm = -1;
        private int beatsPerBar = 4;
        private boolean signatureSet;
        private boolean tempoChanges;
        private boolean signatureChanges;
        private int count;
    }

    private static void readTrack(Reader reader, int end, int trackIndex, Map<Integer, Part> parts, Timing timing) {
        long tick = 0;
        int status = 0;
        String trackName = "";
        List<Part> touched = new ArrayList<>();
        while (reader.at < end) {
            tick += reader.variable();
            int first = reader.u8();
            if (first < 0x80) {
                if (status == 0) {
                    throw new DataException("The MIDI file has data before any event");
                }
                reader.at--;
            } else if (first < 0xF0) {
                status = first;
            }
            if (first == 0xFF) {
                int type = reader.u8();
                int length = reader.variable();
                if (type == 0x03) {
                    trackName = reader.text(length);
                } else if (type == 0x51 && length == 3) {
                    int micros = reader.u8() << 16 | reader.u8() << 8 | reader.u8();
                    if (micros > 0) {
                        double bpm = MICROS_PER_MINUTE / micros;
                        if (timing.bpm < 0) {
                            timing.bpm = bpm;
                        } else if (Math.abs(timing.bpm - bpm) > 0.01) {
                            timing.tempoChanges = true;
                        }
                    }
                } else if (type == 0x58 && length >= 2) {
                    int numerator = reader.u8();
                    int denominator = 1 << Math.min(8, reader.u8());
                    reader.skip(length - 2);
                    int beats = Math.max(1, Math.round(numerator * 4f / denominator));
                    if (!timing.signatureSet) {
                        timing.beatsPerBar = beats;
                        timing.signatureSet = true;
                    } else if (timing.beatsPerBar != beats) {
                        timing.signatureChanges = true;
                    }
                } else {
                    reader.skip(length);
                }
                continue;
            }
            if (first == 0xF0 || first == 0xF7) {
                reader.skip(reader.variable());
                continue;
            }
            if (first > 0xF0) {
                throw new DataException("The MIDI file has an unknown event");
            }
            int kind = status & 0xF0;
            int channel = status & 0x0F;
            int data1 = reader.u8();
            int data2 = kind == 0xC0 || kind == 0xD0 ? 0 : reader.u8();
            if (kind != 0x80 && kind != 0x90) {
                continue;
            }
            if (data1 > 127) {
                throw new DataException("The MIDI file has a bad note");
            }
            Part part = parts.computeIfAbsent(trackIndex * CHANNELS + channel, key -> new Part());
            if (!touched.contains(part)) {
                touched.add(part);
            }
            if (kind == 0x90 && data2 > 0) {
                closeNote(part, data1, tick);
                part.open[data1] = new long[]{tick, data2};
                if (++timing.count > MAX_NOTES) {
                    throw new DataException("The MIDI file has more than " + MAX_NOTES + " notes");
                }
            } else {
                closeNote(part, data1, tick);
            }
        }
        reader.at = end;
        for (Part part : touched) {
            part.name = trackName;
            for (int pitch = 0; pitch < part.open.length; pitch++) {
                closeNote(part, pitch, tick);
            }
        }
    }

    private static void closeNote(Part part, int pitch, long tick) {
        long[] open = part.open[pitch];
        if (open != null) {
            part.open[pitch] = null;
            part.notes.add(new RawNote(open[0], Math.max(tick, open[0] + 1), pitch, (int) open[1]));
        }
    }

    private static Import build(Map<Integer, Part> parts, Timing timing, int division, String sound) {
        List<String> warnings = new ArrayList<>();
        if (timing.tempoChanges) {
            warnings.add("The file changes tempo, and the song keeps only the first tempo");
        }
        if (timing.signatureChanges) {
            warnings.add("The file changes time signature, and the song keeps only the first");
        }
        int beats = timing.beatsPerBar;
        List<MusicSong.Track> tracks = new ArrayList<>();
        List<MusicSong.Clip> clips = new ArrayList<>();
        List<MusicSong.Placement> placements = new ArrayList<>();
        int index = 0;
        for (Map.Entry<Integer, Part> entry : parts.entrySet()) {
            Part part = entry.getValue();
            if (part.notes.isEmpty()) {
                continue;
            }
            part.notes.sort(Comparator.comparingLong(RawNote::start).thenComparingInt(RawNote::pitch));
            index++;
            List<MusicSong.Note> notes = new ArrayList<>(part.notes.size());
            double last = 0;
            for (RawNote note : part.notes) {
                double start = note.start() / (double) division;
                double length = (note.end() - note.start()) / (double) division;
                notes.add(new MusicSong.Note(start, length, note.pitch(), note.velocity() / 127.0));
                last = Math.max(last, start + length);
            }
            double clipLength = Math.max(1, Math.ceil(last / beats - 1e-9)) * beats;
            String id = "part_" + index;
            String name = part.name.isEmpty() ? "Part " + index : part.name;
            if (entry.getKey() % CHANNELS == DRUM_CHANNEL) {
                name += " (drums)";
                warnings.add(name + " is a drum part, so its notes need a drum sound to make sense");
            }
            tracks.add(new MusicSong.Track(id, name, sound, 1, MusicSequencer.DEFAULT_POLYPHONY, false));
            clips.add(new MusicSong.Clip(id, name, clipLength, notes, DataObject.EMPTY));
            placements.add(new MusicSong.Placement(id, id, 0, 1, DataObject.EMPTY, DataObject.EMPTY));
        }
        double bpm = timing.bpm > 0 ? timing.bpm : DEFAULT_BPM;
        MusicSong song = new MusicSong(bpm, beats, MusicSong.DEFAULT.key(), MusicSong.DEFAULT.scale(), MusicSong.DEFAULT.chords(), 1, true,
                DataObject.EMPTY, tracks, clips, placements, List.of());
        return new Import(song, warnings);
    }

    /** What a song loses when written to MIDI, such as generated melodies and game-driven choices. */
    public static List<String> exportWarnings(MusicSong song) {
        List<String> warnings = new ArrayList<>();
        for (MusicSong.Clip clip : song.clips()) {
            if (!clip.melody().keys().isEmpty()) {
                warnings.add("Clip " + clip.name() + " is generated, so it was exported as it sounds at the starting game state");
            }
        }
        for (MusicSong.Clip clip : song.clips()) {
            if (clip.isAudio()) {
                warnings.add("Audio clips can't be stored in MIDI, so they were left out");
                break;
            }
        }
        for (MusicSong.Placement placement : song.placements()) {
            if (!placement.above().keys().isEmpty() || !placement.below().keys().isEmpty()) {
                warnings.add("Clips that depend on game state are exported as always playing");
                break;
            }
        }
        for (MusicSong.Section section : song.sections()) {
            if (!section.next().isEmpty() || !section.branches().isEmpty()) {
                warnings.add("Section jumps aren't exported, so the song plays straight through");
                break;
            }
        }
        return warnings;
    }

    /**
     * Writes a song's written notes as a MIDI file, with one MIDI track per song track.
     *
     * @throws DataException if the song has a mistake
     */
    public static byte[] write(MusicSong song) {
        new SongComposition(song);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes("MThd".getBytes(StandardCharsets.US_ASCII));
        u32(out, 6);
        u16(out, 1);
        u16(out, song.tracks().size() + 1);
        u16(out, EXPORT_TICKS_PER_BEAT);
        chunk(out, tempoTrack(song));
        int channelIndex = 0;
        for (MusicSong.Track track : song.tracks()) {
            int channel = channelIndex % (CHANNELS - 1);
            if (channel >= DRUM_CHANNEL) {
                channel++;
            }
            channelIndex++;
            chunk(out, noteTrack(song, track, channel));
        }
        return out.toByteArray();
    }

    private static byte[] tempoTrack(MusicSong song) {
        ByteArrayOutputStream track = new ByteArrayOutputStream();
        int micros = (int) Math.max(1, Math.min(0xFFFFFF, Math.round(MICROS_PER_MINUTE / song.bpm())));
        variable(track, 0);
        track.writeBytes(new byte[]{(byte) 0xFF, 0x51, 3, (byte) (micros >> 16), (byte) (micros >> 8), (byte) micros});
        variable(track, 0);
        track.writeBytes(new byte[]{(byte) 0xFF, 0x58, 4, (byte) Math.min(255, song.beatsPerBar()), 2, 24, 8});
        endTrack(track);
        return track.toByteArray();
    }

    private record Event(long tick, boolean on, int pitch, int velocity) {
    }

    private static void addNotes(List<Event> events, List<MusicSong.Note> notes, MusicSong.Clip clip, double offset, double from, double limit) {
        for (MusicSong.Note note : notes) {
            double at = offset + note.beat();
            if (note.beat() >= clip.length() || at < from - 1e-9 || at >= limit || note.pitch() < 0 || note.pitch() > 127) {
                continue;
            }
            long start = Math.round(at * EXPORT_TICKS_PER_BEAT);
            long end = Math.max(start + 1, Math.round(Math.min(at + note.length(), limit) * EXPORT_TICKS_PER_BEAT));
            int velocity = (int) Math.max(1, Math.min(127, Math.round(note.velocity() * 127)));
            events.add(new Event(start, true, note.pitch(), velocity));
            events.add(new Event(end, false, note.pitch(), 0));
        }
    }

    private static byte[] noteTrack(MusicSong song, MusicSong.Track track, int channel) {
        List<Event> events = new ArrayList<>();
        for (MusicSong.Placement placement : song.placements()) {
            if (!placement.track().equals(track.id())) {
                continue;
            }
            MusicSong.Clip clip = clipOf(song, placement.clip());
            double end = placement.beat() + placement.span(clip.length());
            NoteGenerator.Settings generated = clip.melody().keys().isEmpty() ? null : NoteGenerator.Settings.read(clip.id(), clip.melody());
            for (int pass = 0; placement.origin() + pass * clip.length() < end - 1e-9; pass++) {
                double offset = placement.origin() + pass * clip.length();
                addNotes(events, clip.notes(), clip, offset, placement.beat(), end);
                if (generated != null) {
                    NoteGenerator.Settings settings = SongComposition.keyframedSettings(clip, generated, offset, name -> song.states().getDouble(name, 0));
                    float amount = settings.state().isEmpty() ? 0 : (float) song.states().getDouble(settings.state(), 0);
                    addNotes(events, NoteGenerator.generate(settings, clip.id(), NoteGenerator.Harmony.of(song), offset, clip.length(), pass, amount), clip, offset, placement.beat(), end);
                }
            }
        }
        events.sort(Comparator.comparingLong(Event::tick).thenComparing(Event::on));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] name = (track.name().isEmpty() ? track.id() : track.name()).getBytes(StandardCharsets.UTF_8);
        variable(out, 0);
        out.write(0xFF);
        out.write(0x03);
        variable(out, name.length);
        out.writeBytes(name);
        long tick = 0;
        for (Event event : events) {
            variable(out, event.tick() - tick);
            tick = event.tick();
            out.write((event.on() ? 0x90 : 0x80) | channel);
            out.write(event.pitch());
            out.write(event.velocity());
        }
        endTrack(out);
        return out.toByteArray();
    }

    private static MusicSong.Clip clipOf(MusicSong song, String id) {
        for (MusicSong.Clip clip : song.clips()) {
            if (clip.id().equals(id)) {
                return clip;
            }
        }
        throw new DataException("A placement uses unknown clip " + id);
    }

    private static void endTrack(ByteArrayOutputStream out) {
        variable(out, 0);
        out.writeBytes(new byte[]{(byte) 0xFF, 0x2F, 0});
    }

    private static void chunk(ByteArrayOutputStream out, byte[] body) {
        out.writeBytes("MTrk".getBytes(StandardCharsets.US_ASCII));
        u32(out, body.length);
        out.writeBytes(body);
    }

    private static void u16(ByteArrayOutputStream out, int value) {
        out.write(value >> 8);
        out.write(value);
    }

    private static void u32(ByteArrayOutputStream out, int value) {
        u16(out, value >>> 16);
        u16(out, value & 0xFFFF);
    }

    private static void variable(ByteArrayOutputStream out, long value) {
        if (value > 0x0FFFFFFFL) {
            throw new DataException("The song is too long for MIDI");
        }
        int started = 0;
        for (int shift = 21; shift > 0; shift -= 7) {
            int part = (int) (value >> shift) & 0x7F;
            if (part != 0 || started != 0) {
                out.write(part | 0x80);
                started = 1;
            }
        }
        out.write((int) value & 0x7F);
    }
}
