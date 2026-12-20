package xyz.volcanobay.empiric.core.sound.music;

import xyz.volcanobay.empiric.core.data.Data;
import xyz.volcanobay.empiric.core.data.value.DataObject;

import java.util.List;
import java.util.function.ToDoubleFunction;

/**
 * A song. Tracks say which instrument plays, clips hold reusable notes, and placements put a clip on a track at a point
 * in the song. Sections optionally name parts of the song and choose where to go next from game state.
 *
 * @param bpm beats per minute
 * @param beatsPerBar how many beats each bar has
 * @param key the root note, such as {@code A3}
 * @param scale a name from {@link Scale#names}
 * @param chords the scale degree of each chord, which generated melodies follow
 * @param barsPerChord how many bars each chord lasts
 * @param loop whether the song starts again after its last bar
 * @param states the starting value of each game state the song reads
 * @param tracks the instruments
 * @param clips the reusable note patterns
 * @param placements where clips play
 * @param sections named parts of the song
 * @param playtest scripted game states for trying the song in the editor
 * @param master the final output every track reaches, with its own level, effects and keyframes
 */
public record MusicSong(
        double bpm,
        @Data(id = "beats_per_bar") int beatsPerBar,
        String key,
        String scale,
        List<Integer> chords,
        @Data(id = "bars_per_chord") int barsPerChord,
        boolean loop,
        DataObject states,
        List<Track> tracks,
        List<Clip> clips,
        List<Placement> placements,
        List<Section> sections,
        List<StateCurve> playtest,
        Track master
) {

    /** The id of the master output wherever a track id is expected. */
    public static final String MASTER = "master";

    private static final double MAX_GAIN = 4;

    public static final MusicSong DEFAULT = new MusicSong(120, 4, "C4", "major", List.of(0), 1, true, DataObject.EMPTY, List.of(), List.of(), List.of(), List.of(), List.of(), masterTrack());

    public MusicSong(double bpm, int beatsPerBar, String key, String scale, List<Integer> chords, int barsPerChord, boolean loop, DataObject states,
                     List<Track> tracks, List<Clip> clips, List<Placement> placements, List<Section> sections) {
        this(bpm, beatsPerBar, key, scale, chords, barsPerChord, loop, states, tracks, clips, placements, sections, List.of(), masterTrack());
    }

    private static Track masterTrack() {
        return new Track(MASTER, "Master", "", 1, 1, false);
    }

    public MusicSong withMaster(Track value) {
        return new MusicSong(bpm, beatsPerBar, key, scale, chords, barsPerChord, loop, states, tracks, clips, placements, sections, playtest, value);
    }

    /** A copy with new tracks. */
    public MusicSong withTracks(List<Track> newTracks) {
        return new MusicSong(bpm, beatsPerBar, key, scale, chords, barsPerChord, loop, states, newTracks, clips, placements, sections, playtest, master);
    }

    /** A copy with a new playtest script. */
    public MusicSong withPlaytest(List<StateCurve> script) {
        return new MusicSong(bpm, beatsPerBar, key, scale, chords, barsPerChord, loop, states, tracks, clips, placements, sections, script, master);
    }

    /**
     * One instrument's row in the song.
     *
     * @param id how clips refer to it
     * @param name the name shown in the editor
     * @param sound the id of its sound definition, unused when it has {@code pads}
     * @param volume how loud it is, where 1 is unchanged
     * @param polyphony how many notes it holds at once
     * @param muted whether it is silent
     * @param mix its pan, effects and tone
     * @param pads the drums of a kit, which each note's pitch chooses between. Empty for a normal instrument
     * @param automation curves and game state links that change its mix over time
     * @param effects the effects its sound passes through, in order
     * @param output the id of the track its sound passes to next, or empty for the main output
     * @param sends copies of its sound passed to other tracks as well, so one sound can split into several paths
     */
    public record Track(String id, String name, String sound, double volume, int polyphony, boolean muted, Mix mix, List<Pad> pads, List<Automation> automation, List<Effect> effects, String output, List<Send> sends) {

        public static final Track DEFAULT = new Track("", "", "", 1, MusicSequencer.DEFAULT_POLYPHONY, false, Mix.DEFAULT, List.of(), List.of(), List.of(), "", List.of());

        public Track(String id, String name, String sound, double volume, int polyphony, boolean muted) {
            this(id, name, sound, volume, polyphony, muted, Mix.DEFAULT, List.of(), List.of(), List.of(), "", List.of());
        }

        public Track withName(String value) {
            return new Track(id, value, sound, volume, polyphony, muted, mix, pads, automation, effects, output, sends);
        }

        public Track withSound(String value) {
            return new Track(id, name, value, volume, polyphony, muted, mix, pads, automation, effects, output, sends);
        }

        public Track withVolume(double value) {
            return new Track(id, name, sound, value, polyphony, muted, mix, pads, automation, effects, output, sends);
        }

        public Track withPolyphony(int value) {
            return new Track(id, name, sound, volume, value, muted, mix, pads, automation, effects, output, sends);
        }

        public Track withMuted(boolean value) {
            return new Track(id, name, sound, volume, polyphony, value, mix, pads, automation, effects, output, sends);
        }

        public Track withMix(Mix value) {
            return new Track(id, name, sound, volume, polyphony, muted, value, pads, automation, effects, output, sends);
        }

        public Track withPads(List<Pad> value) {
            return new Track(id, name, sound, volume, polyphony, muted, mix, value, automation, effects, output, sends);
        }

        public Track withAutomation(List<Automation> value) {
            return new Track(id, name, sound, volume, polyphony, muted, mix, pads, value, effects, output, sends);
        }

        public Track withEffects(List<Effect> value) {
            return new Track(id, name, sound, volume, polyphony, muted, mix, pads, automation, value, output, sends);
        }

        public Track withOutput(String value) {
            return new Track(id, name, sound, volume, polyphony, muted, mix, pads, automation, effects, value, sends);
        }

        public Track withSends(List<Send> value) {
            return new Track(id, name, sound, volume, polyphony, muted, mix, pads, automation, effects, output, value);
        }

        /** The automation for a target, or null. */
        public Automation automationFor(String target) {
            for (Automation entry : automation) {
                if (entry.target().equals(target)) {
                    return entry;
                }
            }
            return null;
        }

        /**
         * Its mix at a beat of the song, with automation applied.
         *
         * @param state gives a game state's value by name
         */
        public MusicMix mixAt(double beat, ToDoubleFunction<String> state) {
            double level = volume;
            double pan = mix.pan();
            double reverb = mix.reverb();
            double echo = mix.echo();
            double bass = mix.bass();
            double treble = mix.treble();
            for (Automation entry : automation) {
                double value = entry.valueAt(beat, state);
                if (Double.isNaN(value)) {
                    continue;
                }
                switch (entry.target()) {
                    case "volume" -> level = value;
                    case "pan" -> pan = value;
                    case "reverb" -> reverb = value;
                    case "echo" -> echo = value;
                    case "bass" -> bass = value;
                    case "treble" -> treble = value;
                    default -> {
                    }
                }
            }
            double gain = volume > 0 ? level / volume : 1;
            return new MusicMix((float) Math.max(0, Math.min(MAX_GAIN, gain)), (float) Math.max(-1, Math.min(1, pan)), unit(reverb), unit(echo), unit(bass), unit(treble));
        }

        private static float unit(double value) {
            return (float) Math.max(0, Math.min(1, value));
        }
    }

    /**
     * A copy of a track's sound passed to another track.
     *
     * @param target the id of the track receiving it
     * @param amount how loud the copy is, from 0 to 1.5
     */
    public record Send(String target, double amount) {

        public static final Send DEFAULT = new Send("", 1);
    }

    /**
     * One effect in a track's chain.
     *
     * @param type the id of its effect type
     * @param enabled whether it is on, so it can be bypassed without losing its settings
     * @param params its settings, where a missing one uses that setting's default
     * @param automation keyframes for its settings, each targeting a setting's key
     * @param inputs what feeds it when the track has parallel paths, or empty to take the effect before it
     * @param toOutput whether it reaches the track's output when the track has parallel paths
     */
    public record Effect(String type, boolean enabled, DataObject params, List<Automation> automation, List<Integer> inputs,
                         @Data(id = "to_output") boolean toOutput) {

        public static final Effect DEFAULT = new Effect("", true, DataObject.EMPTY, List.of(), List.of(), false);

        public Effect(String type, boolean enabled, DataObject params) {
            this(type, enabled, params, List.of(), List.of(), false);
        }

        public Effect(String type, boolean enabled, DataObject params, List<Automation> automation) {
            this(type, enabled, params, automation, List.of(), false);
        }

        /** This effect with different routing. */
        public Effect withRouting(List<Integer> newInputs, boolean newToOutput) {
            return new Effect(type, enabled, params, automation, newInputs, newToOutput);
        }

        /** The keyframes for a setting, or null. */
        public Automation automationFor(String target) {
            return Automation.find(automation, target);
        }
    }

    /**
     * A track's place in the mix.
     *
     * @param pan from -1 (left) to 1 (right)
     * @param reverb how much goes to the room echo, from 0 to 1
     * @param echo how much goes to the repeating echo, from 0 to 1
     * @param bass how much of the low end is kept, from 0 to 1
     * @param treble how much of the high end is kept, from 0 to 1
     */
    public record Mix(double pan, double reverb, double echo, double bass, double treble) {

        public static final Mix DEFAULT = new Mix(0, 0, 0, 1, 1);
    }

    /**
     * One drum in a kit.
     *
     * @param pitch the note that plays it
     * @param name the name shown in the editor
     * @param sound the id of its sound definition
     * @param volume how loud it is, where 1 is unchanged
     */
    public record Pad(int pitch, String name, String sound, double volume) {

        public static final Pad DEFAULT = new Pad(36, "", "", 1);
    }

    /** A point on a curve. */
    public record Point(double beat, double value) {

        public static final Point DEFAULT = new Point(0, 0);

        /** A curve's value at a beat, moving in straight lines between points in beat order. */
        public static double valueAt(List<Point> points, double beat) {
            Point first = points.getFirst();
            if (beat <= first.beat()) {
                return first.value();
            }
            for (int i = 1; i < points.size(); i++) {
                Point next = points.get(i);
                if (beat <= next.beat()) {
                    Point last = points.get(i - 1);
                    double width = next.beat() - last.beat();
                    return width <= 0 ? next.value() : last.value() + (next.value() - last.value()) * (beat - last.beat()) / width;
                }
            }
            return points.getLast().value();
        }
    }

    /**
     * Changes one part of a track's mix over time.
     *
     * @param target what it changes, one of {@link #TARGETS}
     * @param state a game state that drives it, or empty to follow {@code points}
     * @param low the value when the state is 0
     * @param high the value when the state is 1
     * @param points a curve over the song's beats, in beat order
     */
    public record Automation(String target, String state, double low, double high, List<Point> points) {

        /** What can be automated. */
        public static final List<String> TARGETS = List.of("volume", "pan", "reverb", "echo", "bass", "treble");
        /** What the mixer's own faders can automate. */
        public static final List<String> MIXER_TARGETS = List.of("volume", "pan");
        /** Starts a target that sets the level of one drum, followed by the drum's note number. */
        public static final String PAD_PREFIX = "pad:";
        /** Starts a target that sets the amount of one send, followed by the receiving track's id. */
        public static final String SEND_PREFIX = "send:";
        public static final Automation DEFAULT = new Automation("volume", "", 0, 1, List.of());

        /** The entry for a target in a list, or null. */
        public static Automation find(List<Automation> entries, String target) {
            for (Automation entry : entries) {
                if (entry.target().equals(target)) {
                    return entry;
                }
            }
            return null;
        }

        /** Whether it currently overrides the value it targets. */
        public boolean isActive() {
            return !state.isEmpty() || !points.isEmpty();
        }

        /** Its value at a beat, or NaN if it has nothing to follow. */
        public double valueAt(double beat, ToDoubleFunction<String> values) {
            if (!state.isEmpty()) {
                boolean timed = Modulators.isModulator(state) && !Modulators.isFollower(state);
                double amount = timed ? Modulators.value(state, beat) : Math.max(0, Math.min(1, values.applyAsDouble(state)));
                return low + (high - low) * amount;
            }
            return points.isEmpty() ? Double.NaN : Point.valueAt(points, beat);
        }
    }

    /**
     * A game state's value over the song, for trying a song out in the editor. It has no effect in game.
     *
     * @param state the state's name
     * @param points its value over the song's beats, in beat order
     */
    public record StateCurve(String state, List<Point> points) {

        public static final StateCurve DEFAULT = new StateCurve("", List.of());
    }

    /**
     * One note in a clip.
     *
     * @param beat when it starts, in beats from the start of the clip
     * @param length how many beats it is held
     * @param pitch the note number, see {@link Pitch}
     * @param velocity how hard it is played, from 0 to 1
     */
    public record Note(double beat, double length, int pitch, double velocity) {

        public static final Note DEFAULT = new Note(0, 1, 60, 0.7);
    }

    /**
     * A reusable pattern.
     *
     * @param id how placements refer to it
     * @param name the name shown in the editor
     * @param length its length in beats
     * @param notes its written notes
     * @param melody optional rules for generated notes, read by {@link NoteGenerator.Settings#read}
     * @param automation keyframes for the generator's settings, each targeting a key of {@code melody}
     * @param audio the id of a recording this clip plays instead of notes, or empty for a clip of notes. An audio clip
     *              plays at the recording's own speed, so its {@code length} is the recording's length in beats at the
     *              song's tempo.
     */
    public record Clip(String id, String name, double length, List<Note> notes, DataObject melody, List<Automation> automation, String audio) {

        public static final Clip DEFAULT = new Clip("", "", 4, List.of(), DataObject.EMPTY, List.of(), "");

        public Clip(String id, String name, double length, List<Note> notes, DataObject melody) {
            this(id, name, length, notes, melody, List.of(), "");
        }

        public Clip(String id, String name, double length, List<Note> notes, DataObject melody, List<Automation> automation) {
            this(id, name, length, notes, melody, automation, "");
        }

        /**
         * A clip that plays a recording.
         *
         * @param recording the recording's id in {@link xyz.volcanobay.empiric.core.sound.SoundSamples}
         * @param length the recording's length in beats at the song's tempo
         */
        public static Clip ofAudio(String id, String name, String recording, double length) {
            return new Clip(id, name, length, List.of(), DataObject.EMPTY, List.of(), recording);
        }

        /** Whether this clip plays a recording rather than notes. */
        public boolean isAudio() {
            return !audio.isEmpty();
        }

        public Clip withAutomation(List<Automation> value) {
            return new Clip(id, name, length, notes, melody, value, audio);
        }

        /** A copy with another name. */
        public Clip withName(String value) {
            return new Clip(id, value, length, notes, melody, automation, audio);
        }

        /** A copy with another length in beats. */
        public Clip withLength(double value) {
            return new Clip(id, name, value, notes, melody, automation, audio);
        }

        /** A copy with another id and name, for duplicating it. */
        public Clip copiedAs(String newId, String newName) {
            return new Clip(newId, newName, length, notes, melody, automation, audio);
        }

        /** The keyframes for a generator setting, or null. */
        public Automation automationFor(String target) {
            return Automation.find(automation, target);
        }
    }

    /**
     * A clip on a track. A placement longer than its clip loops the clip, and a shorter one cuts it off.
     *
     * @param track the track's id
     * @param clip the clip's id
     * @param beat where it starts in the song
     * @param repeat how many times it plays in a row, used when {@code length} is 0
     * @param length how many beats it lasts on the timeline, or 0 to follow {@code repeat}
     * @param above state names with limits that must be exceeded for it to play
     * @param below state names with limits it must stay under to play
     * @param outside state names with {@code low} and {@code high} limits the value must be outside to play
     * @param offset how many beats into the clip it starts, for a trimmed or split clip
     * @param volume how loud an audio clip plays here, where 1 is the recording's own level. Note clips ignore it.
     * @param fadeIn how many beats an audio clip takes to fade in from the placement's start
     * @param fadeOut how many beats an audio clip takes to fade out before the placement's end
     */
    public record Placement(String track, String clip, double beat, int repeat, double length, DataObject above, DataObject below, DataObject outside, double offset,
                            double volume, @Data(id = "fade_in") double fadeIn, @Data(id = "fade_out") double fadeOut) {

        public static final Placement DEFAULT = new Placement("", "", 0, 1, 0, DataObject.EMPTY, DataObject.EMPTY, DataObject.EMPTY, 0, 1, 0, 0);

        public Placement(String track, String clip, double beat, int repeat, DataObject above, DataObject below) {
            this(track, clip, beat, repeat, 0, above, below, DataObject.EMPTY, 0, 1, 0, 0);
        }

        public Placement(String track, String clip, double beat, int repeat, double length, DataObject above, DataObject below, DataObject outside) {
            this(track, clip, beat, repeat, length, above, below, outside, 0, 1, 0, 0);
        }

        public Placement(String track, String clip, double beat, int repeat, double length, DataObject above, DataObject below, DataObject outside, double offset) {
            this(track, clip, beat, repeat, length, above, below, outside, offset, 1, 0, 0);
        }

        /** How many beats it lasts, given its clip's length. */
        public double span(double clipLength) {
            return length > 0 ? length : repeat * clipLength;
        }

        /** The song beat where the clip's first pass would begin, before any trim. */
        public double origin() {
            return beat - offset;
        }

        /** A copy lasting a number of beats. */
        public Placement withSpan(double span) {
            return new Placement(track, clip, beat, 1, span, above, below, outside, offset, volume, fadeIn, fadeOut);
        }

        /** A copy moved to a track and beat. */
        public Placement at(String newTrack, double newBeat) {
            return new Placement(newTrack, clip, newBeat, repeat, length, above, below, outside, offset, volume, fadeIn, fadeOut);
        }

        /** A copy that plays another clip. */
        public Placement withClip(String newClip) {
            return new Placement(track, newClip, beat, repeat, length, above, below, outside, offset, volume, fadeIn, fadeOut);
        }

        /** A copy starting at a song beat and a point in the clip, lasting a number of beats. */
        public Placement trimmed(double newBeat, double newOffset, double span) {
            return new Placement(track, clip, newBeat, 1, span, above, below, outside, newOffset, volume, fadeIn, fadeOut);
        }

        /** A copy with a new condition. */
        public Placement withRule(StateRule rule) {
            return new Placement(track, clip, beat, repeat, length, rule.above(), rule.below(), rule.outside(), offset, volume, fadeIn, fadeOut);
        }

        /** A copy with another volume and fades, for an audio clip. */
        public Placement withLevel(double newVolume, double newFadeIn, double newFadeOut) {
            return new Placement(track, clip, beat, repeat, length, above, below, outside, offset, newVolume, newFadeIn, newFadeOut);
        }

        /** Its condition, as the editor shows it. */
        public StateRule rule() {
            return StateRule.read(above, below, outside);
        }
    }

    /**
     * A choice of where to go when a section ends.
     *
     * @param to the name of the section to go to
     * @param above state names with limits that must be exceeded
     * @param below state names with limits it must stay under
     * @param outside state names with {@code low} and {@code high} limits the value must be outside
     * @param timing when it may jump, one of {@link #TIMINGS}
     * @param stinger a clip to play once as it jumps, or empty
     * @param stingerTrack the track that plays the stinger
     * @param fade how many beats the new section's notes take to fade in while the old notes ring out
     */
    public record Branch(String to, DataObject above, DataObject below, DataObject outside, String timing, String stinger,
                         @Data(id = "stinger_track") String stingerTrack, double fade) {

        /** Jump when the section ends. */
        public static final String AT_END = "section";
        /** Jump at the next bar. */
        public static final String NEXT_BAR = "bar";
        /** Jump at the next group of four bars within the section. */
        public static final String NEXT_PHRASE = "phrase";
        /** Every timing. */
        public static final List<String> TIMINGS = List.of(AT_END, NEXT_BAR, NEXT_PHRASE);
        public static final Branch DEFAULT = new Branch("", DataObject.EMPTY, DataObject.EMPTY, DataObject.EMPTY, AT_END, "", "", 0);

        public Branch(String to, DataObject above, DataObject below) {
            this(to, above, below, DataObject.EMPTY);
        }

        public Branch(String to, DataObject above, DataObject below, DataObject outside) {
            this(to, above, below, outside, AT_END, "", "", 0);
        }

        /** This branch with a different transition. */
        public Branch withTransition(String newTiming, String newStinger, String newStingerTrack, double newFade) {
            return new Branch(to, above, below, outside, newTiming, newStinger, newStingerTrack, newFade);
        }

        /** A branch to a section under a condition. */
        public static Branch of(String to, StateRule rule) {
            return new Branch(to, rule.above(), rule.below(), rule.outside());
        }

        /** Its condition, as the editor shows it. */
        public StateRule rule() {
            return StateRule.read(above, below, outside);
        }
    }

    /**
     * A named part of the song.
     *
     * @param name its name
     * @param bar the bar it starts on, from 0
     * @param bars how many bars it lasts
     * @param next the section to go to when no branch applies, or empty to carry on
     * @param branches choices checked in order when it ends
     */
    public record Section(String name, int bar, int bars, String next, List<Branch> branches) {

        public static final Section DEFAULT = new Section("", 0, 4, "", List.of());
    }
}
