package xyz.volcanobay.empiric.core.sound.music;

import xyz.volcanobay.empiric.core.sound.SoundDefinition;
import xyz.volcanobay.empiric.core.sound.SoundEngine;
import xyz.volcanobay.empiric.core.sound.SoundVoice;

/** Plays notes through a {@link SoundEngine}, for rendering music offline. */
public final class EngineMusicBackend implements MusicBackend<SoundVoice> {

    private final SoundEngine engine;

    public EngineMusicBackend(SoundEngine engine) {
        this.engine = engine;
    }

    @Override
    public long position() {
        return engine.position();
    }

    @Override
    public SoundVoice start(SoundDefinition definition, long seed, float frequency, float velocity, long sample, long length) {
        SoundVoice voice = engine.play(definition, seed, sample);
        engine.set(voice, "frequency", frequency, sample);
        if (definition.inputIndex("velocity") >= 0) {
            engine.set(voice, "velocity", velocity, sample);
        }
        engine.stop(voice, sample + length);
        return voice;
    }

    @Override
    public boolean slur(SoundVoice voice, float frequency, float velocity, long sample, long end) {
        if (!engine.moveStop(voice, end)) {
            return false;
        }
        engine.set(voice, "frequency", frequency, sample);
        if (voice.definition().inputIndex("velocity") >= 0) {
            engine.set(voice, "velocity", velocity, sample);
        }
        return true;
    }

    @Override
    public void release(SoundVoice voice, long sample) {
        engine.stop(voice, sample);
    }
}
