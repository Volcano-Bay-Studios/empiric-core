package xyz.volcanobay.empiric.core.sound;

/**
 * A named input of a sound definition.
 *
 * @param unit a display label such as {@code Hz}, may be empty
 * @param smoothing seconds a change takes to reach its new value while the sound plays
 */
public record SoundInput(String name, float min, float max, float defaultValue, String unit, float smoothing) {

    public float clamp(float value) {
        return Math.max(min, Math.min(max, value));
    }
}
