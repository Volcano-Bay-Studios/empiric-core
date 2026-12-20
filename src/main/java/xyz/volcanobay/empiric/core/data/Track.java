package xyz.volcanobay.empiric.core.data;

/**
 * What a viewer gets of a synced module, field or map entry, as decided by the trackers given to
 * {@link xyz.volcanobay.empiric.core.module.ModuleType.Builder#track} and
 * {@link xyz.volcanobay.empiric.core.module.ModuleType.Builder#trackEntries}.
 * Going back to {@link #SYNC} from either of the others always sends the field in full again.
 */
public enum Track {

    /**
     * The viewer gets the field.
     */
    SYNC,

    /**
     * Updates stop, and the viewer's client keeps the last value it had.
     */
    PAUSE,

    /**
     * Updates stop, and the viewer's client resets the field to its default.
     */
    CLEAR
}
