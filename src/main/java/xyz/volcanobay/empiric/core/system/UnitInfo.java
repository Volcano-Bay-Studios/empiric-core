package xyz.volcanobay.empiric.core.system;

import java.util.List;

/**
 * What an inspector shows about one scheduled unit.
 *
 * @param id           the system id and the method, as {@code system#method}
 * @param wave         the wave the unit runs in, counted from 0
 * @param reads        module type ids
 * @param writes       module type ids
 * @param querySize    how many tuples the unit runs over, 0 for a method without module parameters
 * @param lastNanos    the time of the last run, summed over its batches
 * @param averageNanos the average time over all runs
 */
public record UnitInfo(String id, String group, String phase, int wave, boolean parallel, List<String> pinReasons,
                       List<String> reads, List<String> writes, int querySize, long lastNanos, long averageNanos) {
}
