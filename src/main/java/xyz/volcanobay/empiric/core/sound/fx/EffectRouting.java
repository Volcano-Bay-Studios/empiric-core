package xyz.volcanobay.empiric.core.sound.fx;

import xyz.volcanobay.empiric.core.sound.music.MusicSong;

import java.util.ArrayList;
import java.util.List;

/**
 * How audio moves between the effects of one track. An effect with no listed inputs takes the one before it, so a plain
 * list is a simple chain. Listed inputs let a track split into parallel paths and merge them again.
 */
public final class EffectRouting {

    /** The input that means the track's own sound. */
    public static final int TRACK = -1;
    /** The input that means an effect is deliberately not connected to anything. */
    public static final int NONE = -2;

    private EffectRouting() {
    }

    /** Whether the effects use anything other than a simple chain. */
    public static boolean isBranched(List<MusicSong.Effect> effects) {
        for (MusicSong.Effect effect : effects) {
            if (!effect.inputs().isEmpty() || effect.toOutput()) {
                return true;
            }
        }
        return false;
    }

    /** What feeds each effect, as effect indexes or {@link #TRACK}. Inputs that aren't earlier effects are dropped. */
    public static int[][] inputs(List<MusicSong.Effect> effects) {
        int[][] result = new int[effects.size()][];
        for (int i = 0; i < result.length; i++) {
            List<Integer> listed = effects.get(i).inputs();
            if (listed.isEmpty()) {
                result[i] = new int[]{i == 0 ? TRACK : i - 1};
                continue;
            }
            List<Integer> valid = new ArrayList<>();
            for (int input : listed) {
                if (input == TRACK || input >= 0 && input < i) {
                    valid.add(input);
                }
            }
            result[i] = new int[valid.size()];
            for (int v = 0; v < result[i].length; v++) {
                result[i][v] = valid.get(v);
            }
        }
        return result;
    }

    /** Which effects reach the track's output. With none marked, that is the last effect. */
    public static boolean[] outputs(List<MusicSong.Effect> effects) {
        boolean[] result = new boolean[effects.size()];
        boolean any = false;
        for (int i = 0; i < result.length; i++) {
            result[i] = effects.get(i).toOutput();
            any |= result[i];
        }
        if (!any && result.length > 0) {
            result[result.length - 1] = true;
        }
        return result;
    }

    /**
     * The effects with one removed. Anything it fed takes its inputs instead, so the paths around it stay connected.
     *
     * @param index the effect to remove
     */
    public static List<MusicSong.Effect> remove(List<MusicSong.Effect> effects, int index) {
        List<MusicSong.Effect> result = new ArrayList<>();
        if (!isBranched(effects)) {
            result.addAll(effects);
            result.remove(index);
            return result;
        }
        int[][] inputs = inputs(effects);
        boolean[] outputs = outputs(effects);
        for (int i = 0; i < effects.size(); i++) {
            if (i == index) {
                continue;
            }
            List<Integer> next = new ArrayList<>();
            for (int input : inputs[i]) {
                if (input == index) {
                    for (int inherited : inputs[index]) {
                        addOnce(next, shifted(inherited, index));
                    }
                } else {
                    addOnce(next, shifted(input, index));
                }
            }
            if (next.isEmpty()) {
                next.add(NONE);
            }
            MusicSong.Effect effect = effects.get(i);
            result.add(new MusicSong.Effect(effect.type(), effect.enabled(), effect.params(), effect.automation(), List.copyOf(next), outputs[i]));
        }
        return result;
    }

    private static int shifted(int input, int removed) {
        return input > removed ? input - 1 : input;
    }

    private static void addOnce(List<Integer> list, int value) {
        if (!list.contains(value)) {
            list.add(value);
        }
    }
}
