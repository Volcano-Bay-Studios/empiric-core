package xyz.volcanobay.empiric.core.module;

import java.util.Set;

/**
 * Where a listener runs when an event is raised on an attachment, given as module type ids. See {@link Subscribe}.
 */
public record EventOrder(Set<String> before, Set<String> after) {

    public static final EventOrder NONE = new EventOrder(Set.of(), Set.of());

    public static EventOrder before(String... typeIds) {
        return new EventOrder(Set.of(typeIds), Set.of());
    }

    public static EventOrder after(String... typeIds) {
        return new EventOrder(Set.of(), Set.of(typeIds));
    }
}
