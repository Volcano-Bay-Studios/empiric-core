package xyz.volcanobay.empiric.core.system;

import java.util.List;

/**
 * Runs the batches of a wave. Tasks never throw.
 */
public interface SystemExecutor {

    /**
     * Starts the tasks, which may run on other threads.
     *
     * @return a runnable that blocks until all the tasks are done
     */
    Runnable start(List<Runnable> tasks);
}
