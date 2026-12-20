package xyz.volcanobay.empiric.core.sound.fx;

/** An effect that reacts to the level of another track, such as ducking under a kick drum. */
public interface KeyedEffect extends AudioEffect {

    /**
     * Sets the level it listens to.
     *
     * @param levels one block of levels that the source track refills each block, or null to listen to nothing
     */
    void setKey(float[] levels);
}
