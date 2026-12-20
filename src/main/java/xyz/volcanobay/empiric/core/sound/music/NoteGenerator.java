package xyz.volcanobay.empiric.core.sound.music;

import xyz.volcanobay.empiric.core.data.DataException;
import xyz.volcanobay.empiric.core.data.tree.DataNode;
import xyz.volcanobay.empiric.core.data.value.DataObject;
import xyz.volcanobay.empiric.core.sound.SoundRandom;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Writes the notes of a generated clip. The same settings, harmony and position always give the same notes.
 *
 * <p>Each pass through a clip keeps one idea and fits it to the chords playing at that moment. Rhythm comes from a fixed
 * ranking of steps, so a higher density only adds notes. Melodies follow a phrase form and a contour, land on chord notes
 * on strong beats, and move by step between them. Chords move to their nearest inversion.
 */
public final class NoteGenerator {

    /** The kinds of part it can write. */
    public static final List<String> STYLES = List.of("melody", "arpeggio", "chords", "bass", "pulse");
    /** How notes are spread over the steps. */
    public static final List<String> RHYTHMS = List.of("natural", "euclidean", "steady", "offbeat");
    /** The overall shape of a melodic phrase. */
    public static final List<String> SHAPES = List.of("arch", "valley", "rise", "fall", "wave", "free");
    /** Orders of phrases. Each letter is one phrase, and a repeated letter is the same idea coming back. */
    public static final List<String> FORMS = List.of("AABA", "ABAC", "AABC", "ABAB", "AAAB", "A");
    /** Orders for playing a chord's notes one at a time. */
    public static final List<String> ARPEGGIOS = List.of("up", "down", "up_down", "down_up", "converge", "pedal", "random");
    /** Ways of playing whole chords. */
    public static final List<String> CHORD_PATTERNS = List.of("held", "rhythm");
    /** Ways of building a bassline. */
    public static final List<String> BASS_PATTERNS = List.of("root", "root_fifth", "octave", "walking", "arpeggio");
    /** The settings that hold whole numbers, so keyframes round them. */
    public static final Set<String> WHOLE_SETTINGS = Set.of("low", "high", "start", "octave", "motif", "move", "rotate", "chord_size", "octaves");

    private static final long MIX = 0x9E3779B97F4A7C15L;
    private static final double EPSILON = 1e-6;
    private static final int MAX_STEPS = 4096;
    private static final int HIGHEST = 127;

    private NoteGenerator() {
    }

    /**
     * The chords and key a generated part follows.
     *
     * @param chords the scale degree of each chord
     * @param barsPerChord how many bars each chord lasts
     */
    public record Harmony(Scale scale, int root, int beatsPerBar, List<Integer> chords, int barsPerChord) {

        /** Reads a song's harmony, using C major in place of a key or scale it doesn't know. */
        public static Harmony of(MusicSong song) {
            Scale scale = Scale.named(song.scale());
            int root = 60;
            try {
                root = Pitch.parse(song.key());
            } catch (IllegalArgumentException e) {
                scale = Scale.MAJOR;
            }
            List<Integer> chords = song.chords().isEmpty() ? List.of(0) : song.chords();
            return new Harmony(scale == null ? Scale.MAJOR : scale, root, Math.max(1, song.beatsPerBar()), chords, Math.max(1, song.barsPerChord()));
        }

        /** The chord's scale degree at a beat of the song. */
        public int chordAt(double beat) {
            int bar = (int) Math.floor(beat / beatsPerBar + EPSILON);
            return chords.get(Math.floorMod(Math.floorDiv(bar, barsPerChord), chords.size()));
        }
    }

    /**
     * What to generate, read from a clip's {@code melody} object.
     *
     * @param style a name from {@link #STYLES}
     * @param idea which idea to write, so a new number gives a new tune
     * @param step the length of one rhythm step in beats
     * @param gate how much of the time until the next note each note is held
     * @param rhythm a name from {@link #RHYTHMS}
     * @param density the share of steps that play, from 0 to 1
     * @param syncopation how far notes favour weak beats, from 0 to 1
     * @param rotate how many steps a Euclidean rhythm is shifted
     * @param swing how far off-beats are delayed, from 0 to 1
     * @param humanize how much note strength varies, from 0 to 1
     * @param shape a name from {@link #SHAPES}
     * @param form a name from {@link #FORMS}
     * @param motif how many bars one phrase lasts
     * @param chordTones how often weak beats also use chord notes, from 0 to 1
     * @param leap the largest jump between notes, in scale steps
     * @param variation how much a returning phrase changes, from 0 to 1
     * @param tension how often strong beats lean on a note next to the chord before resolving, from 0 to 1
     * @param breathe how much silence ends each phrase, from 0 to 1
     * @param resolve whether phrases end by coming to rest on a chord note
     * @param pattern a name from {@link #ARPEGGIOS}, {@link #CHORD_PATTERNS} or {@link #BASS_PATTERNS}
     * @param chordSize how many notes a chord has, where 3 is a triad and 4 adds a seventh
     * @param octaves how many octaves an arpeggio climbs
     * @param spread how open a chord's voicing is, from 0 to 1
     * @param strum how far apart a chord's notes start, from 0 to 1
     * @param low the lowest scale degree from the key
     * @param high the highest scale degree from the key
     * @param center the scale degree the part stays around
     * @param octave octaves added to the whole part
     * @param velocity how hard weak notes are played
     * @param accent how much harder strong beats are played
     * @param state the game state it reacts to, or empty
     * @param stateDensity density added at full state
     * @param stateVelocity velocity added at full state
     * @param stateHeight scale degrees it rises at full state
     */
    public record Settings(String style, int idea, double step, double gate, String rhythm, double density, double syncopation, int rotate, double swing,
                           double humanize, String shape, String form, int motif, double chordTones, int leap, double variation, double tension, double breathe,
                           boolean resolve, String pattern, int chordSize, int octaves, double spread, double strum, int low, int high, int center, int octave,
                           double velocity, double accent, String state, double stateDensity, double stateVelocity, double stateHeight) {

        /**
         * Reads settings, filling in anything missing.
         *
         * @throws DataException if a value can't be used
         */
        public static Settings read(String clipId, DataObject data) {
            double step = data.getDouble("step", 0.5);
            int low = data.getInt("low", 0);
            int high = data.getInt("high", 7);
            int motif = data.getInt("motif", 2);
            if (!(step > 0)) {
                throw new DataException("Clip " + clipId + " needs a melody step above 0");
            }
            if (low > high) {
                throw new DataException("Clip " + clipId + " has a melody low above its high");
            }
            if (motif < 1) {
                throw new DataException("Clip " + clipId + " needs a melody motif of at least 1 bar");
            }
            String style = data.getString("style", "melody");
            if (!STYLES.contains(style)) {
                throw new DataException("Clip " + clipId + " has unknown generator style " + style);
            }
            double chance = data.getDouble("chance", 0.5);
            double onBeat = data.getDouble("downbeat_chance", chance);
            double density = data.getDouble("density", (chance + onBeat) / 2);
            double gate = data.getDouble("gate", Math.min(1.5, data.getDouble("length", step * 0.9) / step));
            double velocity = data.getDouble("velocity", 0.6);
            double accent = data.getDouble("accent", data.getDouble("downbeat_velocity", velocity + 0.15) - velocity);
            int center = Math.max(low, Math.min(high, data.getInt("start", Math.floorDiv(low + high, 2))));
            String form = data.getString("form", "AABA");
            boolean linked = !data.getString("state", "").isEmpty();
            return new Settings(style, data.getInt("idea", 0), step, Math.max(0.05, gate), data.getString("rhythm", "natural"), clamp(density),
                    clamp(data.getDouble("syncopation", 0.15)), data.getInt("rotate", 0), clamp(data.getDouble("swing", 0)), clamp(data.getDouble("humanize", 0.2)),
                    data.getString("shape", "arch"), form.isEmpty() ? "A" : form, motif, clamp(data.getDouble("chord_tones", 0.5)), Math.max(1, data.getInt("move", 3)),
                    clamp(data.getDouble("variation", 0.2)), clamp(data.getDouble("tension", 0.1)), clamp(data.getDouble("breathe", 0.4)), data.getBoolean("resolve", true),
                    data.getString("pattern", defaultPattern(style)), Math.max(1, Math.min(6, data.getInt("chord_size", 3))), Math.max(1, Math.min(4, data.getInt("octaves", 1))),
                    clamp(data.getDouble("spread", 0)), clamp(data.getDouble("strum", 0)), low, high, center, data.getInt("octave", 0), velocity, accent,
                    linked ? data.getString("state", "") : "", linked ? data.getDouble("state_chance", 0) : 0, linked ? data.getDouble("state_velocity", 0) : 0,
                    linked ? data.getDouble("state_height", 0) : data.getDouble("lift", 0));
        }

        private static String defaultPattern(String style) {
            return switch (style) {
                case "arpeggio" -> "up";
                case "chords" -> "held";
                case "bass" -> "root_fifth";
                default -> "";
            };
        }
    }

    private static double clamp(double value) {
        return Math.max(0, Math.min(1, value));
    }

    /**
     * Turns a clip's older link to one game state into ordinary keyframes on the settings it changed.
     *
     * @return the clip, unchanged if it has no such link
     */
    public static MusicSong.Clip migrateStateLink(MusicSong.Clip clip) {
        String state = clip.melody().getString("state", "");
        if (state.isEmpty()) {
            return clip;
        }
        Settings settings = Settings.read(clip.id(), clip.melody());
        List<MusicSong.Automation> automation = new ArrayList<>(clip.automation());
        addLink(automation, "density", state, settings.density(), clamp(settings.density() + settings.stateDensity()));
        addLink(automation, "velocity", state, settings.velocity(), Math.min(1, settings.velocity() + settings.stateVelocity()));
        addLink(automation, "lift", state, 0, settings.stateHeight());
        DataNode melody = clip.melody().node().copy();
        melody.remove("state");
        melody.remove("state_chance");
        melody.remove("state_velocity");
        melody.remove("state_height");
        return new MusicSong.Clip(clip.id(), clip.name(), clip.length(), clip.notes(), DataObject.of(melody), List.copyOf(automation));
    }

    private static void addLink(List<MusicSong.Automation> automation, String key, String state, double low, double high) {
        if (low != high && MusicSong.Automation.find(automation, key) == null) {
            automation.add(new MusicSong.Automation(key, state, low, high, List.of()));
        }
    }

    /**
     * Writes one pass through a clip.
     *
     * @param start the song beat this pass starts on
     * @param length the clip's length in beats
     * @param pass which pass through the placement this is, from 0
     * @param amount the reacting state's value, from 0 to 1
     * @return notes timed from the start of the pass, in order
     */
    public static List<MusicSong.Note> generate(Settings settings, String clipId, Harmony harmony, double start, double length, int pass, float amount) {
        Run run = new Run(settings, harmony, start, length, pass, clamp(amount), clipId.hashCode() * MIX + settings.idea() * 0x100000001B3L);
        switch (settings.style()) {
            case "arpeggio" -> run.arpeggio();
            case "chords" -> run.chords();
            case "bass" -> run.bass();
            case "pulse" -> run.pulse();
            default -> run.melody();
        }
        run.notes.sort(Comparator.comparingDouble(MusicSong.Note::beat));
        return run.notes;
    }

    private static final class Run {

        private final Settings settings;
        private final Harmony harmony;
        private final Scale scale;
        private final double start;
        private final double length;
        private final int pass;
        private final double amount;
        private final long seed;
        private final int steps;
        private final int noteRoot;
        private final int low;
        private final int high;
        private final List<MusicSong.Note> notes = new ArrayList<>();

        private Run(Settings settings, Harmony harmony, double start, double length, int pass, double amount, long seed) {
            this.settings = settings;
            this.harmony = harmony;
            this.scale = harmony.scale();
            this.start = start;
            this.length = length;
            this.pass = pass;
            this.amount = settings.state().isEmpty() ? 1 : amount;
            this.seed = seed;
            this.steps = Math.max(1, Math.min(MAX_STEPS, (int) Math.ceil(length / settings.step() - EPSILON)));
            this.noteRoot = harmony.root() + settings.octave() * 12;
            int rise = (int) Math.round(this.amount * settings.stateHeight());
            this.low = settings.low() + rise;
            this.high = settings.high() + rise;
        }

        private double density() {
            return clamp(settings.density() + amount * settings.stateDensity());
        }

        private int center() {
            return settings.center() + (int) Math.round(amount * settings.stateHeight());
        }

        private int weight(double beat) {
            int bar = harmony.beatsPerBar();
            double inBar = beat - Math.floor(beat / bar) * bar;
            if (inBar < EPSILON || inBar > bar - EPSILON) {
                return 4;
            }
            if (bar % 2 == 0 && Math.abs(inBar - bar / 2.0) < EPSILON) {
                return 3;
            }
            if (Math.abs(inBar - Math.rint(inBar)) < EPSILON) {
                return 2;
            }
            return Math.abs(inBar * 2 - Math.rint(inBar * 2)) < EPSILON ? 1 : 0;
        }

        private float[] rolls(long salt, int count) {
            SoundRandom random = new SoundRandom(seed ^ salt * MIX);
            float[] values = new float[count];
            for (int i = 0; i < count; i++) {
                values[i] = random.nextFloat();
            }
            return values;
        }

        /** Chooses which steps sound. The natural ranking is fixed, so more density only adds steps. */
        private boolean[] rhythm(long salt, int count, double offset) {
            boolean[] hits = new boolean[count];
            double density = density();
            if (density <= 0) {
                return hits;
            }
            int pulses = Math.max(1, Math.min(count, (int) Math.round(density * count)));
            String rhythm = settings.rhythm();
            if (rhythm.equals("steady") || rhythm.equals("euclidean")) {
                int rotate = rhythm.equals("euclidean") ? settings.rotate() : 0;
                for (int i = 0; i < count; i++) {
                    int at = Math.floorMod(i + rotate, count);
                    hits[i] = Math.floorDiv(at * pulses, count) != Math.floorDiv((at - 1) * pulses, count);
                }
                return hits;
            }
            float[] rolls = rolls(salt + 11, count);
            double syncopation = rhythm.equals("offbeat") ? 1 : settings.syncopation();
            List<Integer> order = new ArrayList<>();
            double[] scores = new double[count];
            for (int i = 0; i < count; i++) {
                int weight = weight(offset + i * settings.step());
                scores[i] = weight / 4.0 * (1 - syncopation) + (weight <= 1 ? syncopation * 0.8 : 0) + rolls[i] * 0.3;
                order.add(i);
            }
            if (syncopation < 0.7) {
                scores[0] = 10;
            }
            order.sort(Comparator.comparingDouble(i -> -scores[i]));
            for (int i = 0; i < pulses; i++) {
                hits[order.get(i)] = true;
            }
            return hits;
        }

        private boolean isChordTone(int degree, int chord, int size) {
            int offset = Math.floorMod(degree - chord, scale.size());
            return offset % 2 == 0 && offset / 2 < size;
        }

        private int nearestChordTone(int degree, int chord, int size) {
            int span = Math.max(high - low, scale.size());
            for (int distance = 0; distance <= span; distance++) {
                int below = degree - distance;
                int above = degree + distance;
                if (below >= low && below <= high && isChordTone(below, chord, size)) {
                    return below;
                }
                if (above >= low && above <= high && isChordTone(above, chord, size)) {
                    return above;
                }
            }
            return reflect(degree);
        }

        private int nearestRoot(int degree, int chord) {
            int size = scale.size();
            int best = chord + Math.round((degree - chord) / (float) size) * size;
            while (best > high && best - size >= low) {
                best -= size;
            }
            while (best < low && best + size <= high) {
                best += size;
            }
            return best;
        }

        private int reflect(int degree) {
            int reflected = degree > high ? high - (degree - high) : degree < low ? low + (low - degree) : degree;
            return Math.max(low, Math.min(high, reflected));
        }

        private double contour(double t, char letter, float[] control) {
            String shape = settings.shape();
            double value = switch (shape) {
                case "valley" -> 1 - 2 * Math.sin(Math.PI * t);
                case "rise" -> 2 * t - 1;
                case "fall" -> 1 - 2 * t;
                case "wave" -> Math.sin(2 * Math.PI * t + control[0] * Math.PI);
                case "free" -> {
                    double place = t * (control.length - 1);
                    int index = Math.min(control.length - 2, (int) place);
                    double mix = place - index;
                    yield (control[index] + (control[index + 1] - control[index]) * mix) * 2 - 1;
                }
                default -> 2 * Math.sin(Math.PI * t) - 1;
            };
            return letter == 'B' ? -value * 0.8 : value;
        }

        private void add(double beat, double held, int degree, double velocity) {
            int pitch = scale.note(noteRoot, degree);
            if (pitch >= 0 && pitch <= HIGHEST && beat < length - EPSILON) {
                notes.add(new MusicSong.Note(beat, Math.max(0.03, held), pitch, Math.max(0.02, Math.min(1, velocity))));
            }
        }

        private double swung(int step, double beat) {
            if (step % 2 == 1 && settings.step() <= 0.5 + EPSILON) {
                return beat + settings.step() * settings.swing() * 0.5;
            }
            return beat;
        }

        private double strength(int weight, float roll) {
            double accent = weight >= 3 ? settings.accent() : weight == 2 ? settings.accent() * 0.5 : 0;
            return settings.velocity() + accent + amount * settings.stateVelocity() + (roll - 0.5) * settings.humanize() * 0.2;
        }

        private double untilNext(boolean[] hits, int index, double unitBeats) {
            for (int next = index + 1; next < hits.length; next++) {
                if (hits[next]) {
                    return (next - index) * settings.step();
                }
            }
            return Math.max(settings.step(), unitBeats - index * settings.step());
        }

        private void melody() {
            double unitBeats = Math.min(settings.motif() * (double) harmony.beatsPerBar(), length);
            int unitSteps = Math.max(1, (int) Math.round(unitBeats / settings.step()));
            int units = Math.max(1, (int) Math.ceil(steps / (double) unitSteps - EPSILON));
            String form = settings.form();
            int previous = nearestChordTone(center(), harmony.chordAt(start), 3);
            for (int unit = 0; unit < units; unit++) {
                int position = pass * units + unit;
                previous = phrase(unit, position, form, unitSteps, unitBeats, previous);
            }
        }

        private int phrase(int unit, int position, String form, int unitSteps, double unitBeats, int startDegree) {
            int place = Math.floorMod(position, form.length());
            char letter = form.charAt(place);
            int cycle = Math.floorDiv(position, form.length());
            boolean phraseEnd = place == form.length() - 1;
            boolean halfEnd = form.length() > 1 && place == form.length() / 2 - 1;
            long salt = letter * 131L;
            float[] choice = rolls(salt + 1, unitSteps);
            float[] motion = rolls(salt + 2, unitSteps);
            float[] loudness = rolls(salt + 3, unitSteps);
            float[] control = rolls(salt + 4, 5);
            float[] change = rolls(salt + 5 + cycle * 7919L, unitSteps);
            double unitStart = unit * unitBeats;
            boolean[] hits = rhythm(salt, unitSteps, 0);
            int last = -1;
            int keepUntil = (int) Math.ceil(unitSteps * (1 - settings.breathe() * 0.4));
            for (int i = 0; i < unitSteps; i++) {
                if (hits[i] && i >= keepUntil && i > 0) {
                    hits[i] = false;
                }
                if (hits[i]) {
                    last = i;
                }
            }
            double spreadBy = Math.max(2, (high - low) / 2.0);
            double middle = center() + (letter == 'B' ? 1 : letter == 'C' ? 2 : 0);
            int degree = startDegree;
            int before = startDegree;
            boolean resolving = false;
            for (int i = 0; i < unitSteps; i++) {
                double beat = unitStart + i * settings.step();
                if (!hits[i] || beat >= length - EPSILON) {
                    continue;
                }
                int chord = harmony.chordAt(start + beat);
                int weight = weight(i * settings.step());
                boolean strong = weight >= 2;
                double target = middle + contour(i / (double) unitSteps, letter, control) * spreadBy;
                int next;
                if (resolving) {
                    next = degree - 1;
                    resolving = false;
                } else if (strong) {
                    next = nearestChordTone((int) Math.round((target * 2 + degree) / 3), chord, 3);
                    if (weight >= 3 && choice[i] < settings.tension()) {
                        next = next + 1;
                        resolving = true;
                    }
                } else {
                    next = stepToward(degree, before, target, motion[i]);
                    if (choice[i] < settings.chordTones() && !isChordTone(next, chord, 3)) {
                        next = nearestChordTone(next, chord, 3);
                    }
                }
                if (Math.abs(next - degree) > settings.leap()) {
                    next = degree + Integer.signum(next - degree) * settings.leap();
                }
                if (cycle > 0 && !strong && change[i] < settings.variation()) {
                    next += motion[i] < 0.5f ? 1 : -1;
                }
                next = reflect(next);
                double held = untilNext(hits, i, unitBeats) * settings.gate();
                double loud = strength(weight, loudness[i]);
                if (i == last && settings.resolve() && (phraseEnd || halfEnd)) {
                    next = phraseEnd ? nearestRootOf(next, chord) : nearestFifth(next, chord);
                    held = Math.max(held, (unitSteps - i) * settings.step() * 0.9);
                    resolving = false;
                }
                add(swung(i, beat), held, next, loud);
                before = degree;
                degree = next;
            }
            return degree;
        }

        private int nearestRootOf(int degree, int chord) {
            return nearestOffset(degree, chord, 0);
        }

        private int nearestFifth(int degree, int chord) {
            return nearestOffset(degree, chord, 4);
        }

        private int nearestOffset(int degree, int chord, int offset) {
            int size = scale.size();
            for (int distance = 0; distance <= Math.max(size, high - low); distance++) {
                for (int candidate : new int[]{degree - distance, degree + distance}) {
                    if (candidate >= low && candidate <= high && Math.floorMod(candidate - chord - offset, size) == 0) {
                        return candidate;
                    }
                }
            }
            return nearestChordTone(degree, chord, 3);
        }

        private int stepToward(int degree, int before, double target, float roll) {
            int leapt = degree - before;
            if (Math.abs(leapt) >= 3) {
                return degree - Integer.signum(leapt);
            }
            double gap = target - degree;
            if (Math.abs(gap) < 0.75) {
                return degree + (roll < 0.5f ? 1 : -1);
            }
            int direction = gap > 0 ? 1 : -1;
            if (roll < 0.22f && settings.leap() >= 2) {
                return degree + direction * Math.min(settings.leap(), 2 + (roll < 0.08f ? 1 : 0));
            }
            return degree + direction;
        }

        private void arpeggio() {
            boolean[] hits = rhythm(1, steps, start);
            float[] rolls = rolls(21, steps);
            float[] loudness = rolls(22, steps);
            int size = settings.chordSize();
            for (int i = 0; i < steps; i++) {
                double beat = i * settings.step();
                if (!hits[i]) {
                    continue;
                }
                int chord = harmony.chordAt(start + beat);
                int base = nearestRoot(center(), chord);
                int total = size * settings.octaves();
                int index = arpIndex(i, total, rolls[i]);
                int degree = base + index / size * scale.size() + index % size * 2;
                int weight = weight(start + beat);
                add(swung(i, beat), untilNext(hits, i, length) * settings.gate(), degree, strength(weight, loudness[i]));
            }
        }

        private int arpIndex(int step, int total, float roll) {
            if (total <= 1) {
                return 0;
            }
            int cycle = 2 * (total - 1);
            int wave = Math.floorMod(step, cycle);
            int up = wave < total ? wave : cycle - wave;
            return switch (settings.pattern()) {
                case "down" -> total - 1 - Math.floorMod(step, total);
                case "up_down" -> up;
                case "down_up" -> total - 1 - up;
                case "converge" -> {
                    int at = Math.floorMod(step, total);
                    yield at % 2 == 0 ? at / 2 : total - 1 - at / 2;
                }
                case "pedal" -> step % 2 == 0 ? 0 : 1 + Math.floorMod(step / 2, total - 1);
                case "random" -> (int) (roll * total);
                default -> Math.floorMod(step, total);
            };
        }

        private List<Integer> voicing(int chord, List<Integer> previous) {
            int size = settings.chordSize();
            int octave = scale.size();
            int base = nearestRoot(center(), chord);
            if (previous.isEmpty()) {
                List<Integer> voices = new ArrayList<>();
                for (int i = 0; i < size; i++) {
                    voices.add(base + i * 2);
                }
                return voices;
            }
            List<Integer> best = null;
            int bestCost = Integer.MAX_VALUE;
            for (int inversion = 0; inversion < size; inversion++) {
                for (int shift = -1; shift <= 1; shift++) {
                    List<Integer> voices = new ArrayList<>();
                    for (int i = 0; i < size; i++) {
                        voices.add(base + i * 2 + (i < inversion ? octave : 0) + shift * octave);
                    }
                    voices.sort(null);
                    int cost = 0;
                    for (int i = 0; i < size; i++) {
                        cost += Math.abs(scale.note(noteRoot, voices.get(i)) - scale.note(noteRoot, previous.get(Math.min(i, previous.size() - 1))));
                    }
                    cost += Math.abs(voices.get(size / 2) - center());
                    if (cost < bestCost) {
                        bestCost = cost;
                        best = voices;
                    }
                }
            }
            return best;
        }

        private void chords() {
            boolean held = settings.pattern().equals("held");
            boolean[] hits = held ? chordChanges() : rhythm(1, steps, start);
            float[] loudness = rolls(31, steps);
            List<Integer> voices = List.of();
            int current = Integer.MIN_VALUE;
            for (int i = 0; i < steps; i++) {
                double beat = i * settings.step();
                if (!hits[i]) {
                    continue;
                }
                int chord = harmony.chordAt(start + beat);
                if (chord != current) {
                    voices = voicing(chord, voices);
                    current = chord;
                }
                double hold = untilNext(hits, i, length) * (held ? Math.max(settings.gate(), 0.95) : settings.gate());
                double loud = strength(weight(start + beat), loudness[i]);
                double at = swung(i, beat);
                for (int v = 0; v < voices.size(); v++) {
                    int degree = voices.get(v);
                    if (settings.spread() > 0.5 && v == 1 && voices.size() > 2) {
                        degree -= scale.size();
                    }
                    add(at + v * settings.strum() * 0.12, hold - v * settings.strum() * 0.12, degree, loud * (v == 0 ? 1 : 0.88));
                }
                if (settings.spread() > 0) {
                    add(at, hold, nearestRoot(center(), chord) - scale.size(), loud * (0.5 + settings.spread() * 0.4));
                }
            }
        }

        private boolean[] chordChanges() {
            boolean[] hits = new boolean[steps];
            int current = Integer.MIN_VALUE;
            int bar = Integer.MIN_VALUE;
            int chordBars = harmony.barsPerChord() * harmony.beatsPerBar();
            for (int i = 0; i < steps; i++) {
                double beat = start + i * settings.step();
                int chord = harmony.chordAt(beat);
                int block = (int) Math.floor(beat / chordBars + EPSILON);
                if (chord != current || block != bar) {
                    hits[i] = true;
                    current = chord;
                    bar = block;
                }
            }
            return hits;
        }

        private void bass() {
            boolean[] hits = rhythm(1, steps, start);
            float[] loudness = rolls(41, steps);
            for (int i = 0; i < steps; i++) {
                double beat = i * settings.step();
                if (!hits[i]) {
                    continue;
                }
                int chord = harmony.chordAt(start + beat);
                int root = nearestRoot(center(), chord);
                int weight = weight(start + beat);
                int degree = bassDegree(i, beat, chord, root, weight);
                add(swung(i, beat), untilNext(hits, i, length) * settings.gate(), reflect(degree), strength(weight, loudness[i]));
            }
        }

        private int bassDegree(int step, double beat, int chord, int root, int weight) {
            int perBar = Math.max(1, (int) Math.round(harmony.beatsPerBar() / settings.step()));
            int inBar = Math.floorMod(step, perBar);
            return switch (settings.pattern()) {
                case "root_fifth" -> weight >= 3 || step % 2 == 0 && weight >= 2 && inBar == 0 ? root : weight >= 2 ? fifthBelow(root) : root;
                case "octave" -> step % 2 == 0 ? root : root + scale.size() <= high ? root + scale.size() : root - scale.size();
                case "walking" -> walking(beat, chord, root);
                case "arpeggio" -> root + Math.floorMod(step, Math.max(1, settings.chordSize())) * 2;
                default -> root;
            };
        }

        private int fifthBelow(int root) {
            int fifth = root + 4;
            return fifth > high ? fifth - scale.size() : fifth;
        }

        private int walking(double beat, int chord, int root) {
            int bar = harmony.beatsPerBar();
            double next = (Math.floor((start + beat) / bar + EPSILON) + 1) * bar;
            int upcoming = harmony.chordAt(next);
            double left = next - (start + beat);
            if (left <= 1 + EPSILON && upcoming != chord) {
                int target = nearestRoot(root, upcoming);
                return target + (target > root ? -1 : 1);
            }
            int beatInBar = (int) Math.floor(bar - left + EPSILON);
            return switch (Math.floorMod(beatInBar, 4)) {
                case 1 -> root + 1;
                case 2 -> root + 2;
                case 3 -> root + 4;
                default -> root;
            };
        }

        private void pulse() {
            boolean[] hits = rhythm(1, steps, start);
            float[] loudness = rolls(51, steps);
            for (int i = 0; i < steps; i++) {
                double beat = i * settings.step();
                if (hits[i]) {
                    add(swung(i, beat), untilNext(hits, i, length) * settings.gate(), center(), strength(weight(start + beat), loudness[i]));
                }
            }
        }
    }
}
