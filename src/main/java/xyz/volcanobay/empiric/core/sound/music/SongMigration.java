package xyz.volcanobay.empiric.core.sound.music;

import xyz.volcanobay.empiric.core.data.tree.DataNode;
import xyz.volcanobay.empiric.core.data.value.DataObject;
import xyz.volcanobay.empiric.core.sound.fx.Effects;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns the older per-track Room, Echo, Low and High settings into shared buses and a Tone effect. Songs saved before
 * those existed keep playing the same way, and running this on a converted song changes nothing.
 */
public final class SongMigration {

    /** The id of the shared reverb bus. */
    public static final String ROOM = "bus_room";
    /** The id of the shared echo bus. */
    public static final String ECHO = "bus_echo";

    private static final double ROOM_SIZE = 0.74;
    private static final double ROOM_LEVEL = 1.5;
    private static final double ECHO_TIME = 0.207;
    private static final double ECHO_FEEDBACK = 0.35;

    private SongMigration() {
    }

    /** The song with its older mix settings converted, or the same song if it has none. */
    public static MusicSong migrated(MusicSong song) {
        boolean needsRoom = false;
        boolean needsEcho = false;
        boolean changed = false;
        List<MusicSong.Track> tracks = new ArrayList<>();
        for (MusicSong.Track track : song.tracks()) {
            MusicSong.Track converted = convert(track);
            changed |= converted != track;
            needsRoom |= sendsTo(converted, ROOM);
            needsEcho |= sendsTo(converted, ECHO);
            tracks.add(converted);
        }
        if (!changed) {
            return song;
        }
        MusicSong result = song.withTracks(List.copyOf(tracks));
        if (needsRoom) {
            result = withBus(result, ROOM);
        }
        if (needsEcho) {
            result = withBus(result, ECHO);
        }
        return result;
    }

    private static boolean sendsTo(MusicSong.Track track, String bus) {
        for (MusicSong.Send send : track.sends()) {
            if (send.target().equals(bus)) {
                return true;
            }
        }
        return false;
    }

    private static MusicSong.Track convert(MusicSong.Track track) {
        MusicSong.Mix mix = track.mix();
        MusicSong.Automation reverb = track.automationFor("reverb");
        MusicSong.Automation echo = track.automationFor("echo");
        MusicSong.Automation bass = track.automationFor("bass");
        MusicSong.Automation treble = track.automationFor("treble");
        boolean tone = mix.bass() < 1 || mix.treble() < 1 || bass != null || treble != null;
        if (mix.reverb() <= 0 && mix.echo() <= 0 && reverb == null && echo == null && !tone) {
            return track;
        }
        List<MusicSong.Send> sends = new ArrayList<>(track.sends());
        if (mix.reverb() > 0 || reverb != null) {
            sends.add(new MusicSong.Send(ROOM, mix.reverb()));
        }
        if (mix.echo() > 0 || echo != null) {
            sends.add(new MusicSong.Send(ECHO, mix.echo()));
        }
        List<MusicSong.Automation> automation = new ArrayList<>();
        for (MusicSong.Automation entry : track.automation()) {
            switch (entry.target()) {
                case "reverb" -> automation.add(retarget(entry, MusicSong.Automation.SEND_PREFIX + ROOM));
                case "echo" -> automation.add(retarget(entry, MusicSong.Automation.SEND_PREFIX + ECHO));
                case "bass", "treble" -> {
                }
                default -> automation.add(entry);
            }
        }
        List<MusicSong.Effect> effects = new ArrayList<>(track.effects());
        if (tone) {
            DataNode params = DataNode.object();
            params.put("low", DataNode.of(mix.bass()));
            params.put("high", DataNode.of(mix.treble()));
            List<MusicSong.Automation> toneKeys = new ArrayList<>();
            if (bass != null) {
                toneKeys.add(retarget(bass, "low"));
            }
            if (treble != null) {
                toneKeys.add(retarget(treble, "high"));
            }
            effects.add(new MusicSong.Effect(Effects.TONE, true, DataObject.of(params), List.copyOf(toneKeys)));
        }
        return track.withMix(new MusicSong.Mix(mix.pan(), 0, 0, 1, 1)).withEffects(List.copyOf(effects))
                .withSends(List.copyOf(sends)).withAutomation(List.copyOf(automation));
    }

    private static MusicSong.Automation retarget(MusicSong.Automation entry, String target) {
        return new MusicSong.Automation(target, entry.state(), entry.low(), entry.high(), entry.points());
    }

    /** The song with a shared bus added if it doesn't have it yet. */
    public static MusicSong withBus(MusicSong song, String bus) {
        for (MusicSong.Track track : song.tracks()) {
            if (track.id().equals(bus)) {
                return song;
            }
        }
        String sound = song.tracks().isEmpty() ? "" : song.tracks().getFirst().sound();
        boolean room = bus.equals(ROOM);
        DataNode params = DataNode.object();
        params.put("mix", DataNode.of(1.0));
        if (room) {
            params.put("size", DataNode.of(ROOM_SIZE));
        } else {
            params.put("time", DataNode.of(ECHO_TIME));
            params.put("feedback", DataNode.of(ECHO_FEEDBACK));
        }
        MusicSong.Effect effect = new MusicSong.Effect(room ? "empiric:reverb" : "empiric:delay", true, DataObject.of(params));
        MusicSong.Track track = new MusicSong.Track(bus, room ? "Room" : "Echo", sound, room ? ROOM_LEVEL : 1, 1, false)
                .withEffects(List.of(effect));
        List<MusicSong.Track> tracks = new ArrayList<>(song.tracks());
        tracks.add(track);
        return song.withTracks(List.copyOf(tracks));
    }
}
