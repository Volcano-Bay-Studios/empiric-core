package xyz.volcanobay.empiric.core.data;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a field as serializable.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface Data {

    String id() default "";

    /**
     * On load, if {@link Encoding#KEYED}, will try to fetch fields from the alias fields if id misses
     */
    String[] aliases() default {};

    boolean optional() default false;

    /**
     * On a record component, marks the one that a lone JSON value fills. A record read from {@code 5}, from
     * {@code "text"} or from an array that doesn't fit the array form sets this component and leaves the others at
     * their defaults. Without any, the first component is used.
     */
    boolean primary() default false;

    /**
     * On a {@code Pair} or {@code Triple} field or record component, the names of its parts. The value is then read
     * and written as an object with these keys, for example {@code {"item": "a", "count": 3}}.
     */
    String[] names() default {};

    boolean save() default true;

    boolean sync() default true;

    /**
     * Synced fields are tracked by default, so you don't need to call {@code markDirty}.
     * Set this to false for a field that is expensive to compare, and mark it dirty yourself.
     */
    boolean track() default true;

    /**
     * If enabled, the field still syncs from the server to the client, and changes made on the client
     * are also sent back to the server, following the same dirty rules.
     */
    boolean clientMutable() default false;

    /**
     * For a {@code Map} or {@code Set} field. On true, syncs only the entries marked with {@code Module.markDirty(field, key)} and
     * {@code Module.markRemoved(field, key)} instead of the whole field, and lets a module track the entries one by one.
     * Marking the field itself still sends all of it. It can't be combined with
     * {@link #clientMutable()} or {@link #optional()}.
     */
    boolean delta() default false;

    /**
     * The fewest ticks between sends of this field. A change made sooner waits until the interval is up, and only the
     * latest value is sent, so use it for fast changing data that can arrive late. 0 sends on the tick it changed.
     */
    int interval() default 0;
}
