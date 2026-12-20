package xyz.volcanobay.empiric.core.system;

import xyz.volcanobay.empiric.core.attachment.Attachment;
import xyz.volcanobay.empiric.core.module.Module;
import xyz.volcanobay.empiric.core.module.ModuleSystem;
import xyz.volcanobay.empiric.core.module.ModuleType;

import java.util.ArrayList;
import java.util.List;

/**
 * Collects structural changes made by a system while it runs. The scheduler applies them on the main thread after the
 * wave, ordered by unit, then batch, then the order they were added in. A buffer belongs to one batch, so it needs no
 * locking.
 */
public final class CommandBuffer {

    private final ModuleSystem modules;
    private final List<Runnable> ops = new ArrayList<>();

    CommandBuffer(ModuleSystem modules) {
        this.modules = modules;
    }

    public <M extends Module<A>, A extends Attachment> void attach(A attachment, ModuleType<M, A> type) {
        ops.add(() -> modules.attach(attachment, type));
    }

    public <M extends Module<A>, A extends Attachment> void detach(A attachment, ModuleType<M, A> type) {
        ops.add(() -> modules.detach(attachment, type));
    }

    /**
     * Runs the task on the main thread when the buffer is applied.
     */
    public void run(Runnable task) {
        ops.add(task);
    }

    boolean isEmpty() {
        return ops.isEmpty();
    }

    void apply() {
        for (Runnable op : ops) {
            op.run();
        }
        ops.clear();
    }
}
