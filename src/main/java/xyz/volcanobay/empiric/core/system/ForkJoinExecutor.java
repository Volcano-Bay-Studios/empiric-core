package xyz.volcanobay.empiric.core.system;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;

/**
 * Runs tasks on a fork join pool, the common pool unless one is given.
 */
public final class ForkJoinExecutor implements SystemExecutor {

    private final ForkJoinPool pool;

    public ForkJoinExecutor() {
        this(ForkJoinPool.commonPool());
    }

    public ForkJoinExecutor(ForkJoinPool pool) {
        this.pool = pool;
    }

    @Override
    public Runnable start(List<Runnable> tasks) {
        List<ForkJoinTask<?>> started = new ArrayList<>(tasks.size());
        for (Runnable task : tasks) {
            started.add(pool.submit(task));
        }
        return () -> {
            for (ForkJoinTask<?> task : started) {
                task.join();
            }
        };
    }
}
