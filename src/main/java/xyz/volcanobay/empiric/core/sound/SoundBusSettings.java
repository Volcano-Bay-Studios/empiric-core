package xyz.volcanobay.empiric.core.sound;

import xyz.volcanobay.empiric.core.data.Data;

/**
 * How a mixer bus treats the voices on it. Every effect is off by default.
 *
 * @param threshold the level in decibels above which compression starts, where 0 or above turns it off
 * @param ratio how strongly levels above the threshold are reduced, where 4 means 4 dB in becomes 1 dB out
 * @param attack seconds compression takes to engage
 * @param release seconds compression takes to let go
 * @param reverb how much of the bus is sent to reverb, from 0 to 1
 * @param reverbDecay seconds the reverb takes to die away
 * @param echo how much of the bus is sent to echo, from 0 to 1
 * @param echoDelay seconds between echoes, up to about 0.2
 * @param echoFeedback how much of each echo feeds the next, from 0 to 1
 */
public record SoundBusSettings(
        double threshold,
        double ratio,
        double attack,
        double release,
        double reverb,
        @Data(id = "reverb_decay") double reverbDecay,
        double echo,
        @Data(id = "echo_delay") double echoDelay,
        @Data(id = "echo_feedback") double echoFeedback
) {

    public static final SoundBusSettings DEFAULT = new SoundBusSettings(0, 4, 0.01, 0.15, 0, 1.5, 0, 0.1, 0.4);
}
