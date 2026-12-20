package xyz.volcanobay.empiric.core.sound.music;

import xyz.volcanobay.empiric.core.data.DataException;
import xyz.volcanobay.empiric.core.sound.ManagedVoice;
import xyz.volcanobay.empiric.core.sound.SoundDefinition;
import xyz.volcanobay.empiric.core.sound.SoundFormat;
import xyz.volcanobay.empiric.core.sound.SoundOutput;
import xyz.volcanobay.empiric.core.sound.SoundVoiceManager;
import xyz.volcanobay.empiric.core.sound.fx.MixGraph;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Map;
import java.util.function.Function;

/** Renders one pass of a song to a 16-bit stereo WAV file, faster than real time and without an audio device. */
public final class SongRenderer {

    private static final int BLOCK = SoundFormat.BLOCK_SIZE;
    private static final int HEADER = 44;
    private static final int VOICES = 1024;
    private static final long LOOKAHEAD = BLOCK * 4L;
    private static final long MAX_SAMPLES = SoundFormat.SAMPLE_RATE * 60L * 20;
    private static final long MAX_TAIL = SoundFormat.SAMPLE_RATE * 15L;

    private SongRenderer() {
    }

    private static final class Voice extends ManagedVoice {

        private final MixGraph.Channel channel;
        private float gain = 1;
        private float played = 1;

        private Voice(SoundDefinition definition, long seed, MixGraph.Channel channel) {
            super(definition, seed);
            this.channel = channel;
        }
    }

    private static final class Output implements SoundOutput {

        @Override
        public boolean acquire(ManagedVoice voice) {
            return true;
        }

        @Override
        public void submit(ManagedVoice managed, float[] samples, int count) {
            Voice voice = (Voice) managed;
            voice.channel.add(samples, count, voice.played, voice.gain);
            voice.played = voice.gain;
        }

        @Override
        public void release(ManagedVoice voice) {
        }
    }

    private record Backend(MixGraph graph, SoundVoiceManager manager) implements MusicBackend<Voice> {

        @Override
        public long position() {
            return manager.clock();
        }

        @Override
        public Voice start(SoundDefinition definition, long seed, float frequency, float velocity, long sample, long length) {
            return start(MusicSong.MASTER, definition, seed, frequency, velocity, sample, length);
        }

        @Override
        public Voice start(String channel, SoundDefinition definition, long seed, float frequency, float velocity, long sample, long length) {
            MixGraph.Channel target = graph.channel(channel);
            Voice voice = new Voice(definition, seed, target == null ? graph.channel(MusicSong.MASTER) : target);
            voice.presetInput(definition.inputIndex("frequency"), frequency);
            int velocityInput = definition.inputIndex("velocity");
            if (velocityInput >= 0) {
                voice.presetInput(velocityInput, velocity);
            }
            voice.setLength(length);
            manager.playAt(voice, sample);
            return voice;
        }

        @Override
        public void channelMix(String channel, MusicMix mix) {
            MixGraph.Channel target = graph.channel(channel);
            if (target != null) {
                target.setMix(mix);
            }
        }

        @Override
        public void channelEffect(String channel, int effect, String param, float value) {
            MixGraph.Channel target = graph.channel(channel);
            if (target != null) {
                target.setEffect(effect, param, value);
            }
        }

        @Override
        public void release(Voice voice, long sample) {
            manager.releaseAt(voice, sample);
        }

        @Override
        public boolean slur(Voice voice, float frequency, float velocity, long sample, long end) {
            return manager.slurAt(voice, sample, end, frequency, velocity);
        }

        @Override
        public void mix(Voice voice, MusicMix mix) {
            voice.gain = mix.gain();
        }

        @Override
        public void startAudio(AudioCue cue) {
            graph.play(cue);
        }

        @Override
        public void stopAudio(Object owner, long sample) {
            graph.stopAudio(owner, sample);
        }
    }

    /**
     * Writes one pass of a song, plus its ringing tail, to a file.
     *
     * @param instruments finds a sound by id
     * @param seed decides the song's randomness
     * @param states the game states to hold while it renders
     * @param file the WAV file to write
     * @return how many stereo samples were written
     * @throws DataException if the song has a mistake or is too long
     */
    public static long export(MusicSong song, Function<String, SoundDefinition> instruments, long seed, Map<String, Float> states, Path file) throws IOException {
        SongComposition composition = new SongComposition(song);
        MixGraph graph = new MixGraph();
        graph.configure(song);
        float[] left = new float[BLOCK];
        float[] right = new float[BLOCK];
        graph.render(left, right);
        SoundVoiceManager manager = new SoundVoiceManager(new Output(), VOICES, () -> 0L);
        MusicClock clock = new MusicClock(song.bpm(), 0);
        MusicSequencer<Voice> sequencer = new MusicSequencer<>(new Backend(graph, manager), clock, composition, instruments, seed,
                composition.beatsPerBar(), LOOKAHEAD, Long.MAX_VALUE / 2);
        for (Map.Entry<String, Integer> limit : composition.polyphony().entrySet()) {
            sequencer.polyphony(limit.getKey(), limit.getValue());
        }
        for (Map.Entry<String, Float> state : states.entrySet()) {
            sequencer.setState(state.getKey(), state.getValue());
        }
        long end = clock.sampleAt(composition.bars() * (double) composition.beatsPerBar());
        if (end > MAX_SAMPLES) {
            throw new DataException("The song is too long to export, the limit is 20 minutes");
        }
        Files.createDirectories(file.toAbsolutePath().getParent());
        long written = 0;
        try (FileChannel out = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
            out.write(ByteBuffer.allocate(HEADER));
            ByteBuffer pcm = ByteBuffer.allocate(BLOCK * 4).order(ByteOrder.LITTLE_ENDIAN);
            while (written < end || written < end + MAX_TAIL && (graph.isAwake() || manager.voiceCount() > 0)) {
                if (written < end) {
                    for (String follower : composition.followers()) {
                        sequencer.setState(follower, graph.meter(Modulators.argument(follower)).follow());
                    }
                    sequencer.pump();
                }
                long blockStart = manager.clock();
                manager.renderBlock();
                graph.playAudio(blockStart);
                graph.render(left, right);
                pcm.clear();
                for (int i = 0; i < BLOCK; i++) {
                    pcm.putShort(toPcm(left[i]));
                    pcm.putShort(toPcm(right[i]));
                }
                pcm.flip();
                out.write(pcm);
                written += BLOCK;
            }
            out.position(0);
            out.write(header(written));
        }
        return written;
    }

    private static short toPcm(float sample) {
        return (short) Math.round(Math.max(-1, Math.min(1, sample)) * Short.MAX_VALUE);
    }

    private static ByteBuffer header(long samples) {
        int bytes = (int) (samples * 4);
        ByteBuffer header = ByteBuffer.allocate(HEADER).order(ByteOrder.LITTLE_ENDIAN);
        header.put("RIFF".getBytes(java.nio.charset.StandardCharsets.US_ASCII)).putInt(36 + bytes);
        header.put("WAVEfmt ".getBytes(java.nio.charset.StandardCharsets.US_ASCII)).putInt(16);
        header.putShort((short) 1).putShort((short) 2).putInt(SoundFormat.SAMPLE_RATE).putInt(SoundFormat.SAMPLE_RATE * 4);
        header.putShort((short) 4).putShort((short) 16);
        header.put("data".getBytes(java.nio.charset.StandardCharsets.US_ASCII)).putInt(bytes);
        header.flip();
        return header;
    }
}
