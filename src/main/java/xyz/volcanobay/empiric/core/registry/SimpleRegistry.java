package xyz.volcanobay.empiric.core.registry;

import java.util.*;

/**
 * A plain registry that maps ids to values and to indexes, in the order they were registered.
 * <p>
 * Once frozen, its own entries are fixed, but a session layer can sit on top: {@link #openSession()} starts one,
 * {@link #registerSession} adds entries that a server's content brings, and {@link #closeSession()} takes them all
 * away again when the player leaves. Session entries come after the frozen ones, so their indexes never move.
 */
public final class SimpleRegistry<T> {

    private final List<String> ids = new ArrayList<>();
    private final List<T> values = new ArrayList<>();
    private final Map<String, T> byId = new HashMap<>();
    private final Map<T, Integer> indices = new IdentityHashMap<>();
    private boolean frozen;
    private int sessionStart = -1;

    public synchronized void register(String id, T value) {
        if (frozen) {
            throw new IllegalStateException("Can't register " + id + ", the registry is frozen");
        }
        if (byId.putIfAbsent(id, value) != null) {
            throw new IllegalStateException(id + " is already registered");
        }
        indices.put(value, values.size());
        ids.add(id);
        values.add(value);
    }

    public T get(String id) {
        return byId.get(id);
    }

    public T byIndex(int index) {
        return values.get(index);
    }

    /**
     * The index of the value, or -1 if it isn't registered.
     */
    public int indexOf(T value) {
        Integer index = indices.get(value);
        return index == null ? -1 : index;
    }

    public int size() {
        return values.size();
    }

    public List<String> ids() {
        return Collections.unmodifiableList(ids);
    }

    public void freeze() {
        frozen = true;
    }

    /**
     * Starts a session layer, dropping the entries of one that is still open.
     */
    public synchronized void openSession() {
        closeSession();
        sessionStart = values.size();
    }

    public synchronized boolean isSessionOpen() {
        return sessionStart >= 0;
    }

    /**
     * Adds an entry for the open session, even when the registry is frozen.
     *
     * @throws IllegalStateException if no session is open or the id is taken
     */
    public synchronized void registerSession(String id, T value) {
        if (sessionStart < 0) {
            throw new IllegalStateException("Can't add " + id + " to a session, none is open");
        }
        if (byId.putIfAbsent(id, value) != null) {
            throw new IllegalStateException(id + " is already registered");
        }
        indices.put(value, values.size());
        ids.add(id);
        values.add(value);
    }

    /**
     * Whether the id belongs to the open session rather than the registry's own entries.
     */
    public synchronized boolean isSessionEntry(String id) {
        int index = ids.indexOf(id);
        return sessionStart >= 0 && index >= sessionStart;
    }

    /**
     * Removes every session entry and ends the session. Does nothing when none is open.
     */
    public synchronized void closeSession() {
        if (sessionStart < 0) {
            return;
        }
        for (int i = values.size() - 1; i >= sessionStart; i--) {
            byId.remove(ids.remove(i));
            indices.remove(values.remove(i));
        }
        sessionStart = -1;
    }

    public boolean isFrozen() {
        return frozen;
    }
}
