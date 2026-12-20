package xyz.volcanobay.empiric.core.module;

/**
 * A payload that a handler can cancel. Once it is cancelled, {@link ModuleSystem#raise} calls no further handlers.
 */
public abstract class CancellableEvent {

    private boolean cancelled;

    public void cancel() {
        cancelled = true;
    }

    public boolean isCancelled() {
        return cancelled;
    }
}
