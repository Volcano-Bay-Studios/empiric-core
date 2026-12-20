package xyz.volcanobay.empiric.core.sound.music;

/**
 * How one track is mixed at a moment in the song.
 *
 * @param gain how much louder or quieter than its notes were written, where 1 is unchanged
 * @param pan where it sits, from -1 (left) through 0 (center) to 1 (right)
 * @param reverb how much is sent to the room echo, from 0 to 1
 * @param echo how much is sent to the repeating echo, from 0 to 1
 * @param bass how much of the low end is kept, from 0 to 1
 * @param treble how much of the high end is kept, from 0 to 1
 */
public record MusicMix(float gain, float pan, float reverb, float echo, float bass, float treble) {

    /** Leaves a track as written. */
    public static final MusicMix FLAT = new MusicMix(1, 0, 0, 0, 1, 1);
}
