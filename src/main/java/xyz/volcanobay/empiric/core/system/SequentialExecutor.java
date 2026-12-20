package xyz.volcanobay.empiric.core.system;

import java.util.List;

/**
 * Runs every task on the calling thread, in order. Useful for debugging and for checking that results don't depend on
 * threads.
 */
public final class SequentialExecutor implements SystemExecutor {

    @Override
    public Runnable start(List<Runnable> tasks) {
        for (Runnable task : tasks) {
            task.run();
        }
        return () -> {
        };
    }
}
