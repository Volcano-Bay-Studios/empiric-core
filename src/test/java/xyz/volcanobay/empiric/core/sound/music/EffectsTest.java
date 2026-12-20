package xyz.volcanobay.empiric.core.sound.music;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import xyz.volcanobay.empiric.core.sound.SoundSamples;
import xyz.volcanobay.empiric.core.data.DataException;
import xyz.volcanobay.empiric.core.data.TestJson;
import xyz.volcanobay.empiric.core.data.tree.DataNode;
import xyz.volcanobay.empiric.core.data.value.DataObject;
import xyz.volcanobay.empiric.core.sound.SoundDefinition;
import xyz.volcanobay.empiric.core.sound.SoundEngine;
import xyz.volcanobay.empiric.core.sound.SoundFormat;
import xyz.volcanobay.empiric.core.sound.SoundNodeRegistry;
import xyz.volcanobay.empiric.core.sound.SoundVoice;
import xyz.volcanobay.empiric.core.sound.fx.AudioEffect;
import xyz.volcanobay.empiric.core.sound.fx.EffectPresets;
import xyz.volcanobay.empiric.core.sound.fx.EffectRouting;
import xyz.volcanobay.empiric.core.sound.fx.Effects;
import xyz.volcanobay.empiric.core.sound.fx.MixGraph;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class EffectsTest {

    private static final int BLOCK = SoundFormat.BLOCK_SIZE;

    private static float[] sine(double frequency, int offset) {
        float[] out = new float[BLOCK];
        for (int i = 0; i < BLOCK; i++) {
            out[i] = (float) (0.5 * Math.sin(2 * Math.PI * frequency * (offset + i) / SoundFormat.SAMPLE_RATE));
        }
        return out;
    }

    private static float peak(float[] samples) {
        float peak = 0;
        for (float sample : samples) {
            peak = Math.max(peak, Math.abs(sample));
        }
        return peak;
    }

    private static float settle(AudioEffect effect, double frequency) {
        float last = 0;
        for (int block = 0; block < 40; block++) {
            float[] left = sine(frequency, block * BLOCK);
            float[] right = left.clone();
            effect.process(left, right, BLOCK);
            last = peak(left);
        }
        return last;
    }

    private static DataObject params(String key, double value) {
        DataNode node = DataNode.object();
        node.put(key, DataNode.of(value));
        return DataObject.of(node);
    }

    private static MusicSong.Track track(String id, String output, List<MusicSong.Effect> effects) {
        return new MusicSong.Track(id, id, "empiric:tone", 1, 4, false).withEffects(effects).withOutput(output);
    }

    private static MusicSong song(MusicSong.Track... tracks) {
        return MusicSong.DEFAULT.withTracks(List.of(tracks));
    }

    @Test
    void everyEffectStaysFiniteAndBounded() {
        for (Effects.EffectType type : Effects.types()) {
            AudioEffect effect = Effects.create(type.id());
            for (int block = 0; block < 200; block++) {
                float[] left = sine(220, block * BLOCK);
                float[] right = left.clone();
                effect.process(left, right, BLOCK);
                for (float sample : left) {
                    assertTrue(Float.isFinite(sample) && Math.abs(sample) < 8, type.id() + " produced " + sample);
                }
            }
        }
    }

    @Test
    void lowPassRemovesHighNotes() {
        AudioEffect filter = Effects.create("empiric:filter");
        filter.set("cutoff", 300);
        assertTrue(settle(filter, 8000) < 0.02f);
        assertTrue(settle(filter, 80) > 0.4f);
    }

    @Test
    void eqBoostsItsBandAndCurveAgrees() {
        AudioEffect eq = Effects.create("empiric:eq");
        eq.set("g3", 12);
        assertEquals(2.0, settle(eq, 1000), 0.25);
        double[] db = new double[1];
        Effects.eqCurve(params("g3", 12), new double[]{1000}, db);
        assertEquals(12, db[0], 0.5);
    }

    @Test
    void compressorTurnsLoudSoundDown() {
        AudioEffect compressor = Effects.create("empiric:compressor");
        compressor.set("threshold", -24);
        compressor.set("ratio", 10);
        assertTrue(settle(compressor, 440) < 0.2f);
    }

    @Test
    void delayRepeatsAfterItsTime() {
        AudioEffect delay = Effects.create("empiric:delay");
        delay.set("time", BLOCK * 2f / SoundFormat.SAMPLE_RATE);
        delay.set("mix", 1);
        float[] left = sine(440, 0);
        float[] right = left.clone();
        delay.process(left, right, BLOCK);
        assertEquals(0, peak(left), 1e-6);
        float[] silentLeft = new float[BLOCK];
        float[] silentRight = new float[BLOCK];
        delay.process(silentLeft, silentRight, BLOCK);
        delay.process(silentLeft, silentRight, BLOCK);
        assertTrue(peak(silentLeft) > 0.4f);
    }

    @Test
    void limiterKeepsALoudMixUnderFullScale() {
        MixGraph graph = new MixGraph();
        graph.configure(song(track("a", "", List.of()), track("b", "", List.of())));
        float[] left = new float[BLOCK];
        float[] right = new float[BLOCK];
        graph.render(left, right);
        float loudest = 0;
        for (int block = 0; block < 40; block++) {
            graph.channel("a").add(sine(220, block * BLOCK), BLOCK, 3);
            graph.channel("b").add(sine(331, block * BLOCK), BLOCK, 3);
            graph.render(left, right);
            loudest = Math.max(loudest, Math.max(peak(left), peak(right)));
        }
        assertTrue(loudest <= 0.98f, "peaked at " + loudest);
        assertTrue(loudest > 0.8f, "turned down too far, to " + loudest);
    }

    @Test
    void masterEffectsAndLevelApplyToTheWholeMix() {
        MixGraph graph = new MixGraph();
        MusicSong plain = song(track("a", "", List.of()));
        MusicSong.Track quiet = new MusicSong.Track(MusicSong.MASTER, "Master", "", 0.25, 1, false);
        graph.configure(plain.withMaster(quiet));
        float[] left = new float[BLOCK];
        float[] right = new float[BLOCK];
        graph.render(left, right);
        float[] note = sine(440, 0);
        float full = peak(note);
        float heard = 0;
        for (int block = 0; block < 4; block++) {
            graph.channel("a").add(sine(440, block * BLOCK), BLOCK, 1);
            graph.render(left, right);
            heard = Math.max(heard, peak(left));
        }
        assertEquals(full * 0.25f, heard, 0.03f);
    }

    @Test
    void songsSavedBeforeTheMasterStillLoad() {
        MusicSong loaded = TestJson.read(TestJson.specs(), MusicSong.class, "{'bpm': 90, 'tracks': [{'id': 't', 'sound': 'x:y'}]}");
        assertEquals(MusicSong.MASTER, loaded.master().id());
        assertEquals(1, loaded.master().volume());
    }

    @Test
    void oldRoomEchoAndToneBecomeBusesAndAnEffect() {
        MusicSong.Automation keyed = new MusicSong.Automation("reverb", "danger", 0, 1, List.of());
        MusicSong.Track old = new MusicSong.Track("a", "A", "x:y", 1, 4, false)
                .withMix(new MusicSong.Mix(0.2, 0.5, 0.25, 0.8, 1)).withAutomation(List.of(keyed));
        MusicSong converted = SongMigration.migrated(song(old));
        MusicSong.Track track = converted.tracks().getFirst();
        assertEquals(0.2, track.mix().pan(), 1e-9);
        assertEquals(0, track.mix().reverb(), 1e-9);
        assertEquals(List.of(SongMigration.ROOM, SongMigration.ECHO), track.sends().stream().map(MusicSong.Send::target).toList());
        assertEquals(Effects.TONE, track.effects().getLast().type());
        assertNotNull(track.automationFor(MusicSong.Automation.SEND_PREFIX + SongMigration.ROOM));
        assertEquals(3, converted.tracks().size());
        assertSame(converted, SongMigration.migrated(converted));
        assertDoesNotThrow(() -> new SongComposition(converted));
    }

    @Test
    void keyframedChangesGlideInsteadOfJumping() {
        MixGraph graph = new MixGraph();
        graph.configure(song(track("a", "", List.of(new MusicSong.Effect("empiric:gain", true, params("gain", 0))))));
        float[] left = new float[BLOCK];
        float[] right = new float[BLOCK];
        float[] steady = new float[BLOCK];
        java.util.Arrays.fill(steady, 0.5f);
        graph.render(left, right);
        graph.channel("a").setEffect(0, "gain", 0);
        for (int block = 0; block < 12; block++) {
            graph.channel("a").add(steady, BLOCK, 1);
            graph.render(left, right);
        }
        graph.channel("a").setEffect(0, "gain", -24);
        float biggest = 0;
        float last = left[BLOCK - 1];
        for (int block = 0; block < 12; block++) {
            graph.channel("a").add(steady, BLOCK, 1);
            graph.render(left, right);
            for (int i = 0; i < BLOCK; i++) {
                biggest = Math.max(biggest, Math.abs(left[i] - last));
                last = left[i];
            }
        }
        assertTrue(last < 0.08f, "never reached the new level, at " + last);
        assertTrue(biggest < 0.1f, "jumped by " + biggest);
    }

    @Test
    void parallelPathsInsideATrackAddTogether() {
        MusicSong.Effect quiet = new MusicSong.Effect("empiric:gain", true, params("gain", -6.0206)).withRouting(List.of(EffectRouting.TRACK), true);
        MusicSong.Effect other = new MusicSong.Effect("empiric:gain", true, params("gain", -6.0206)).withRouting(List.of(EffectRouting.TRACK), true);
        MixGraph graph = new MixGraph();
        graph.configure(song(track("a", "", List.of(quiet, other))));
        float[] left = new float[BLOCK];
        float[] right = new float[BLOCK];
        graph.render(left, right);
        float[] note = sine(440, 0);
        for (int block = 0; block < 3; block++) {
            graph.channel("a").add(note, BLOCK, 1);
            graph.render(left, right);
        }
        assertEquals(peak(note), peak(left), 0.01);
    }

    @Test
    void removingAnEffectKeepsThePathsAroundIt() {
        MusicSong.Effect first = new MusicSong.Effect("empiric:eq", true, DataObject.EMPTY).withRouting(List.of(EffectRouting.TRACK), false);
        MusicSong.Effect middle = new MusicSong.Effect("empiric:gain", true, DataObject.EMPTY).withRouting(List.of(0), false);
        MusicSong.Effect last = new MusicSong.Effect("empiric:delay", true, DataObject.EMPTY).withRouting(List.of(1), true);
        List<MusicSong.Effect> left = EffectRouting.remove(List.of(first, middle, last), 1);
        assertEquals(2, left.size());
        assertEquals(List.of(0), left.get(1).inputs());
        assertThrows(DataException.class, () -> new SongComposition(song(track("a", "", List.of(first.withRouting(List.of(1), true), last)))));
    }

    @Test
    void modulatorsMoveKeyframesInTimeWithTheSong() {
        MusicSong.Automation wave = new MusicSong.Automation("pan", Modulators.timed("triangle", 4), -1, 1, List.of());
        assertEquals(-1, wave.valueAt(0, name -> 0), 1e-9);
        assertEquals(1, wave.valueAt(2, name -> 0), 1e-9);
        assertEquals(-1, wave.valueAt(4, name -> 0), 1e-9);
        assertEquals(Modulators.value("~drift:2", 7.3), Modulators.value("~drift:2", 7.3));
        for (String shape : Modulators.SHAPES) {
            for (double beat = 0; beat < 32; beat += 0.13) {
                double value = Modulators.value(Modulators.timed(shape, 3), beat);
                assertTrue(value >= 0 && value <= 1, shape + " gave " + value);
            }
        }
        MusicSong.Automation follow = new MusicSong.Automation("volume", Modulators.follower("kick"), 1, 0.2, List.of());
        assertEquals(0.6, follow.valueAt(0, name -> name.equals(Modulators.follower("kick")) ? 0.5 : 0), 1e-9);
        MusicSong song = song(track("a", "", List.of()).withAutomation(List.of(follow)));
        assertEquals(List.of(Modulators.follower("kick")), Modulators.followers(song));
    }

    @Test
    void aSongRendersToAValidWavFile(@TempDir java.nio.file.Path folder) throws java.io.IOException {
        SoundDefinition tone = SoundDefinition.builder().input("frequency", 20, 8000, 440).input("velocity", 0, 1, 1)
                .node("o", "empiric:sine", n -> n.set("frequency", "$frequency").set("amplitude", "$velocity"))
                .node("e", "empiric:adsr", n -> n.set("attack", 0.005).set("decay", 0.01).set("sustain", 0.8).set("release", 0.02))
                .node("out", "empiric:multiply", n -> n.set("a", "o").set("b", "e"))
                .output("out").build(SoundNodeRegistry.withBuiltins());
        MusicSong.Clip clip = new MusicSong.Clip("c", "c", 4, List.of(new MusicSong.Note(0, 1, 60, 0.8)), DataObject.EMPTY);
        MusicSong song = new MusicSong(120, 4, "C4", "major", List.of(0), 1, false, DataObject.EMPTY,
                List.of(new MusicSong.Track("a", "A", "x:tone", 1, 4, false)), List.of(clip),
                List.of(new MusicSong.Placement("a", "c", 0, 1, DataObject.EMPTY, DataObject.EMPTY)), List.of());
        java.nio.file.Path file = folder.resolve("out/song.wav");
        long samples = SongRenderer.export(song, id -> tone, 1, java.util.Map.of(), file);
        assertTrue(samples >= 96000, "only " + samples + " samples");
        byte[] bytes = java.nio.file.Files.readAllBytes(file);
        assertEquals(44 + samples * 4, bytes.length);
        assertEquals("RIFF", new String(bytes, 0, 4, java.nio.charset.StandardCharsets.US_ASCII));
        boolean sound = false;
        for (int i = 44; i + 1 < bytes.length; i += 2) {
            sound |= bytes[i] != 0 || bytes[i + 1] != 0;
        }
        assertTrue(sound, "the file is silent");
    }

    @Test
    void aSamplePlaysAsAnInstrumentForItsWholeLength(@TempDir java.nio.file.Path folder) throws java.io.IOException {
        float[] recording = new float[24000];
        java.util.Arrays.fill(recording, 0.5f);
        SoundSamples.replace(java.util.Map.of("test:hit", recording));
        try {
            java.util.function.Function<String, SoundDefinition> instruments = SampleInstruments.resolver(id -> null, SoundNodeRegistry.withBuiltins());
            assertNull(instruments.apply("sample:test:missing"));
            assertSame(instruments.apply("sample:test:hit"), instruments.apply("sample:test:hit"));
            MusicSong.Clip clip = new MusicSong.Clip("c", "c", 4, List.of(new MusicSong.Note(0, 0.05, 60, 1)), DataObject.EMPTY);
            MusicSong song = new MusicSong(120, 4, "C4", "major", List.of(0), 1, false, DataObject.EMPTY,
                    List.of(new MusicSong.Track("a", "A", "sample:test:hit", 1, 4, false)), List.of(clip),
                    List.of(new MusicSong.Placement("a", "c", 0, 1, DataObject.EMPTY, DataObject.EMPTY)), List.of());
            java.nio.file.Path file = folder.resolve("sample.wav");
            SongRenderer.export(song, instruments, 1, java.util.Map.of(), file);
            java.nio.ByteBuffer bytes = java.nio.ByteBuffer.wrap(java.nio.file.Files.readAllBytes(file)).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            int quarterSecond = 44 + 12000 * 4;
            assertTrue(Math.abs(bytes.getShort(quarterSecond)) > 1000, "the sample stopped when its short note ended");
            int afterEnd = 44 + 36000 * 4;
            assertTrue(Math.abs(bytes.getShort(afterEnd)) < 100, "the sample kept going after it ended");
        } finally {
            SoundSamples.replace(java.util.Map.of());
        }
    }

    @Test
    void everyTrackGoesThroughTheGraph() {
        MixGraph graph = new MixGraph();
        graph.configure(song(track("plain", "", List.of())));
        assertNotNull(graph.channel("plain"));
    }

    @Test
    void trackPassesThroughItsBusToTheOutput() {
        MixGraph graph = new MixGraph();
        MusicSong.Effect quiet = new MusicSong.Effect("empiric:gain", true, params("gain", -6.02));
        graph.configure(song(track("lead", "bus", List.of()), track("bus", "", List.of(quiet))));
        float[] left = new float[BLOCK];
        float[] right = new float[BLOCK];
        graph.render(left, right);
        MixGraph.Channel lead = graph.channel("lead");
        assertNotNull(lead);
        assertNotNull(graph.channel("bus"));
        float[] note = sine(440, 0);
        lead.add(note, BLOCK, 1);
        graph.render(left, right);
        assertEquals(peak(note) / 2, peak(left), 0.01);
    }

    @Test
    void bypassedEffectChangesNothing() {
        MixGraph graph = new MixGraph();
        MusicSong.Effect off = new MusicSong.Effect("empiric:gain", false, params("gain", -24));
        graph.configure(song(track("lead", "", List.of(off))));
        float[] left = new float[BLOCK];
        float[] right = new float[BLOCK];
        graph.render(left, right);
        float[] note = sine(440, 0);
        graph.channel("lead").add(note, BLOCK, 1);
        graph.render(left, right);
        for (int i = 0; i + MixGraph.LATENCY < BLOCK; i++) {
            assertEquals(note[i], left[i + MixGraph.LATENCY], 1e-6f);
        }
    }

    @Test
    void graphSleepsAfterSilence() {
        MixGraph graph = new MixGraph();
        graph.configure(song(track("lead", "", List.of(new MusicSong.Effect("empiric:reverb", true, DataObject.EMPTY)))));
        float[] left = new float[BLOCK];
        float[] right = new float[BLOCK];
        graph.render(left, right);
        graph.channel("lead").add(sine(440, 0), BLOCK, 1);
        graph.render(left, right);
        assertTrue(graph.isAwake());
        for (int block = 0; block < 60 * SoundFormat.SAMPLE_RATE / BLOCK && graph.isAwake(); block++) {
            graph.render(left, right);
        }
        assertFalse(graph.isAwake());
    }

    @Test
    void outputLoopsAreRefused() {
        MusicSong looped = song(track("a", "b", List.of()), track("b", "a", List.of()));
        assertThrows(DataException.class, () -> new SongComposition(looped));
        assertTrue(MixGraph.wouldLoop(song(track("a", "b", List.of()), track("b", "", List.of())), "b", "a"));
    }

    @Test
    void unknownEffectIsRefused() {
        MusicSong bad = song(track("a", "", List.of(new MusicSong.Effect("empiric:nope", true, DataObject.EMPTY))));
        assertThrows(DataException.class, () -> new SongComposition(bad));
    }

    @Test
    void effectsLoadFromJsonAndOldTracksStillLoad() {
        String json = """
                {"tracks": [
                  {"id": "old", "sound": "empiric:tone"},
                  {"id": "new", "sound": "empiric:tone", "output": "old", "effects": [
                    {"type": "empiric:delay", "enabled": false, "params": {"time": 0.5}}
                  ]}
                ]}
                """;
        MusicSong loaded = TestJson.read(TestJson.specs(), MusicSong.class, json);
        assertTrue(loaded.tracks().getFirst().effects().isEmpty());
        assertEquals("", loaded.tracks().getFirst().output());
        MusicSong.Effect effect = loaded.tracks().get(1).effects().getFirst();
        assertFalse(effect.enabled());
        assertEquals(0.5, effect.params().getDouble("time", 0));
        assertEquals("old", loaded.tracks().get(1).output());
    }

    @Test
    void oneTrackSplitsIntoTwoPathsThatMergeAgain() {
        MixGraph graph = new MixGraph();
        MusicSong.Effect half = new MusicSong.Effect("empiric:gain", true, params("gain", -6.02));
        MusicSong.Track lead = track("lead", "", List.of()).withSends(List.of(new MusicSong.Send("bus", 1)));
        graph.configure(song(lead, track("bus", "", List.of(half))));
        float[] left = new float[BLOCK];
        float[] right = new float[BLOCK];
        graph.render(left, right);
        float[] note = sine(440, 0);
        graph.channel("lead").add(note, BLOCK, 1);
        graph.render(left, right);
        assertEquals(peak(note) * 1.5f, peak(left), 0.01);
    }

    @Test
    void keyframedSendAmountChangesTheSplit() {
        MixGraph graph = new MixGraph();
        MusicSong.Track lead = track("lead", "", List.of()).withSends(List.of(new MusicSong.Send("bus", 1)));
        graph.configure(song(lead, track("bus", "", List.of())));
        float[] left = new float[BLOCK];
        float[] right = new float[BLOCK];
        graph.render(left, right);
        graph.channel("lead").setEffect(-1, "bus", 0);
        float[] note = sine(440, 0);
        for (int block = 0; block < 3; block++) {
            graph.channel("lead").add(note, BLOCK, 1);
            graph.render(left, right);
        }
        assertEquals(peak(note), peak(left), 0.01);
    }

    @Test
    void sendLoopsAreRefused() {
        MusicSong.Track a = track("a", "", List.of()).withSends(List.of(new MusicSong.Send("b", 1)));
        MusicSong.Track b = track("b", "", List.of()).withSends(List.of(new MusicSong.Send("a", 1)));
        assertThrows(DataException.class, () -> new SongComposition(song(a, b)));
        assertTrue(MixGraph.wouldLoop(song(a, track("b", "", List.of())), "b", "a"));
    }

    @Test
    void duckerTurnsATrackDownWhileItsSourcePlays() {
        DataNode params = DataNode.object();
        params.put(Effects.SOURCE, DataNode.of("kick"));
        params.put("amount", DataNode.of(1.0));
        params.put("attack", DataNode.of(0.1));
        MusicSong.Effect duck = new MusicSong.Effect(Effects.DUCK, true, DataObject.of(params));
        MixGraph graph = new MixGraph();
        graph.configure(song(track("pad", "", List.of(duck)), track("kick", "bus", List.of()), track("bus", "", List.of(new MusicSong.Effect("empiric:gain", true, params("gain", -36))))));
        float[] left = new float[BLOCK];
        float[] right = new float[BLOCK];
        graph.render(left, right);
        assertNotNull(graph.channel("kick"));
        graph.channel("pad").add(sine(440, 0), BLOCK, 1);
        graph.render(left, right);
        float open = peak(left);
        for (int block = 1; block < 4; block++) {
            graph.channel("pad").add(sine(440, block * BLOCK), BLOCK, 1);
            graph.channel("kick").add(sine(60, block * BLOCK), BLOCK, 1);
            graph.render(left, right);
        }
        assertTrue(peak(left) < open * 0.2f, "ducked to " + peak(left) + " from " + open);
    }

    @Test
    void meterFollowsTheTrackAndFalls() {
        MixGraph graph = new MixGraph();
        graph.configure(song(track("lead", "", List.of(new MusicSong.Effect("empiric:gain", true, DataObject.EMPTY)))));
        float[] left = new float[BLOCK];
        float[] right = new float[BLOCK];
        graph.render(left, right);
        float[] note = sine(440, 0);
        graph.channel("lead").add(note, BLOCK, 1);
        graph.render(left, right);
        float first = graph.level("lead");
        assertEquals(peak(note), first, 0.01);
        assertTrue(graph.level("lead") < first);
    }

    @Test
    void everyPresetIsAValidChain() {
        for (EffectPresets.Preset preset : EffectPresets.all()) {
            assertDoesNotThrow(() -> new SongComposition(song(track("lead", "", preset.effects()))), preset.name());
        }
    }

    @Test
    void bitcrusherReducesTheLevelsInTheSound() {
        AudioEffect crusher = Effects.create("empiric:bitcrusher");
        crusher.set("bits", 2);
        crusher.set("rate", 1);
        float[] left = sine(440, 0);
        float[] right = left.clone();
        crusher.process(left, right, BLOCK);
        java.util.Set<Float> levels = new java.util.HashSet<>();
        for (float sample : left) {
            levels.add(sample);
        }
        assertTrue(levels.size() <= 5, "kept " + levels.size() + " levels");
    }

    private static SoundDefinition effectSound(String type) {
        return SoundDefinition.builder().input("frequency", 20, 8000, 330)
                .node("o", "empiric:saw", n -> n.set("frequency", "$frequency"))
                .node("fx", type, n -> n.set("in", "o"))
                .output("fx").build(SoundNodeRegistry.withBuiltins());
    }

    private static float[] renderChunks(SoundDefinition definition, int total, int chunk) {
        SoundEngine engine = new SoundEngine();
        engine.play(definition, 7, 0);
        float[] out = new float[total];
        for (int at = 0; at < total; at += chunk) {
            engine.render(out, at, Math.min(chunk, total - at));
        }
        return out;
    }

    @Test
    void effectNodesWorkInASoundAndIgnoreBlockSize() {
        for (String type : List.of("empiric:eq", "empiric:compressor", "empiric:distortion", "empiric:reverb", "empiric:chorus", "empiric:phaser", "empiric:bitcrusher")) {
            float[] whole = renderChunks(effectSound(type), 12000, 512);
            assertTrue(peak(whole) > 0.001f, type + " is silent");
            for (float sample : whole) {
                assertTrue(Float.isFinite(sample), type + " produced " + sample);
            }
            for (int chunk : new int[]{1, 7, 63, 65, 500}) {
                assertArrayEquals(whole, renderChunks(effectSound(type), 12000, chunk), type + " changed with chunk " + chunk);
            }
        }
    }

    @Test
    void keyframedEffectSettingReachesTheChain() {
        MusicSong.Automation curve = new MusicSong.Automation("gain", "", 0, 1, List.of(new MusicSong.Point(0, -6.02)));
        MusicSong.Effect effect = new MusicSong.Effect("empiric:gain", true, DataObject.EMPTY, List.of(curve));
        MusicSong keyed = song(track("lead", "", List.of(effect)));
        MixGraph graph = new MixGraph();
        graph.configure(keyed);
        float[] left = new float[BLOCK];
        float[] right = new float[BLOCK];
        graph.render(left, right);
        SongComposition composition = new SongComposition(keyed);
        MusicSequencer<SoundVoice> sequencer = new MusicSequencer<>(new EngineMusicBackend(new SoundEngine()), new MusicClock(120, 0), composition, id -> null, 1, 4, 9600, 4800);
        composition.automateEffects("lead", 0, sequencer, (index, param, value) -> graph.channel("lead").setEffect(index, param, value));
        float[] note = sine(440, 0);
        graph.channel("lead").add(note, BLOCK, 1);
        graph.render(left, right);
        assertEquals(peak(note) / 2, peak(left), 0.01);
    }

    @Test
    void oldStateLinkBecomesKeyframes() {
        DataNode melody = DataNode.object();
        melody.put("density", DataNode.of(0.4));
        melody.put("state", DataNode.of("danger"));
        melody.put("state_chance", DataNode.of(0.3));
        melody.put("state_height", DataNode.of(2.0));
        MusicSong.Clip migrated = NoteGenerator.migrateStateLink(new MusicSong.Clip("c", "C", 4, List.of(), DataObject.of(melody)));
        assertFalse(migrated.melody().has("state"));
        MusicSong.Automation density = migrated.automationFor("density");
        assertEquals("danger", density.state());
        assertEquals(0.4, density.low(), 1e-6);
        assertEquals(0.7, density.high(), 1e-6);
        assertEquals(2, migrated.automationFor("lift").high(), 1e-6);
    }

    @Test
    void keyframedGeneratorSettingChangesTheNotes() {
        DataNode melody = DataNode.object();
        melody.put("density", DataNode.of(0.0));
        melody.put("rhythm", DataNode.of("steady"));
        MusicSong.Automation busy = new MusicSong.Automation("density", "", 0, 1, List.of(new MusicSong.Point(0, 1)));
        MusicSong.Clip quiet = new MusicSong.Clip("c", "C", 4, List.of(), DataObject.of(melody));
        MusicSong.Track lead = new MusicSong.Track("t", "T", "empiric:tone", 1, 4, false);
        MusicSong.Placement placement = new MusicSong.Placement("t", "c", 0, 1, DataObject.EMPTY, DataObject.EMPTY);
        assertTrue(notesIn(new MusicSong(120, 4, "C4", "major", List.of(0), 1, true, DataObject.EMPTY, List.of(lead), List.of(quiet), List.of(placement), List.of())) == 0);
        MusicSong.Clip keyed = quiet.withAutomation(List.of(busy));
        assertTrue(notesIn(new MusicSong(120, 4, "C4", "major", List.of(0), 1, true, DataObject.EMPTY, List.of(lead), List.of(keyed), List.of(placement), List.of())) > 0);
    }

    private static int notesIn(MusicSong song) {
        int[] count = {0};
        MusicBackend<Integer> backend = new MusicBackend<>() {
            @Override
            public long position() {
                return 0;
            }

            @Override
            public Integer start(SoundDefinition definition, long seed, float frequency, float velocity, long sample, long length) {
                count[0]++;
                return count[0];
            }

            @Override
            public void release(Integer voice, long sample) {
            }
        };
        SoundDefinition tone = SoundDefinition.builder().input("frequency", 20, 8000, 440)
                .node("o", "empiric:sine", n -> n.set("frequency", "$frequency")).output("o").build(SoundNodeRegistry.withBuiltins());
        new MusicSequencer<>(backend, new MusicClock(song.bpm(), 0), new SongComposition(song), id -> tone, 1, song.beatsPerBar(), 95999, 95999).pump();
        return count[0];
    }
}
