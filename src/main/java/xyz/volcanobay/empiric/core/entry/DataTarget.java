package xyz.volcanobay.empiric.core.entry;

import xyz.volcanobay.empiric.core.data.schema.Schema;
import xyz.volcanobay.empiric.core.data.tree.DataNode;

import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * A kind of thing a {@link TargetedDataType} entry can attach to, such as blocks or entities. The target owns one
 * reserved JSON key. An entry lists the things it covers under that key, as one string or an array of strings.
 *
 * @param <C> what a lookup passes in to ask whether an entry applies
 */
public interface DataTarget<C> {

    /**
     * The reserved JSON key, for example {@code "blocks"}.
     */
    String key();

    /**
     * Turns the value under {@link #key()} into selectors. Use {@link DataNode#elementsOrSelf()} to read the list. An
     * element that can't be used is reported through {@code warnings} and left out. This must not throw for bad
     * data.
     */
    List<Selector<C>> compile(String typeId, String entryId, DataNode selectors, Consumer<String> warnings);

    /**
     * What one selector under {@link #key()} looks like, for editors. The default is any string.
     */
    default Schema describe() {
        return Schema.TEXT;
    }

    /**
     * Whether the same candidate object always gives the same answer until the next reload, so the type may cache
     * the result. Leave this false for candidates such as entities and players.
     */
    default boolean cacheable() {
        return false;
    }

    /**
     * The key that {@link Selector#exactKeys()} holds, for a candidate. Only needed when this target's selectors
     * return exact keys. Null means the candidate has no key.
     */
    default Object keyOf(C candidate) {
        return null;
    }

    interface Selector<C> {

        int WILDCARD = 0;
        int TAG = 1;
        int EXACT = 2;

        boolean matches(C candidate);

        /**
         * How narrow the selector is, used to break ties between entries of the same priority. Exact ids rank above
         * tags and tags above wildcards.
         */
        int specificity();

        /**
         * When this selector matches exactly the candidates whose {@link DataTarget#keyOf} is in the returned set,
         * the type indexes it instead of scanning it. Null for any other selector.
         */
        default Set<Object> exactKeys() {
            return null;
        }
    }
}
