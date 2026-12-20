package xyz.volcanobay.empiric.core.data.value;

import xyz.volcanobay.empiric.core.EmpiricCore;
import xyz.volcanobay.empiric.core.data.DataException;
import xyz.volcanobay.empiric.core.data.Encoding;
import xyz.volcanobay.empiric.core.data.SpecRegistry;
import xyz.volcanobay.empiric.core.data.layout.KeyedFormat;
import xyz.volcanobay.empiric.core.data.tree.DataNode;
import xyz.volcanobay.empiric.core.data.tree.TreeDataBuffer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * A read-only bag of loose values from a structured object, for a few settings that don't need a class.
 *
 * <p>Keys are matched like record keys, so {@code script_fraction} and {@code scriptFraction} find the same value. A
 * value that is missing or null gives the default. A value of the wrong type throws a {@link DataException} that names
 * the key. {@link #get(String, Class)} reads a value with the spec of its class, so it works for any type that has a
 * spec, such as {@link IntRange} and {@link Color}.
 */
public final class DataObject {

    public static final DataObject EMPTY = new DataObject(DataNode.object(), null);

    private final DataNode node;
    private final SpecRegistry registry;
    private final Map<String, DataNode> index;

    DataObject(DataNode node, SpecRegistry registry) {
        this.node = node;
        this.registry = registry;
        this.index = KeyedFormat.indexKeys(node.entries());
    }

    /**
     * A bag over the object, which is not copied. Values are parsed with the default engine's specs.
     */
    public static DataObject of(DataNode node) {
        if (!node.isObject()) {
            throw new DataException("Expected an object but found " + node);
        }
        return new DataObject(node, null);
    }

    public DataNode node() {
        return node;
    }

    public boolean has(String key) {
        DataNode value = KeyedFormat.find(index, key);
        return value != null && !value.isNull();
    }

    public Set<String> keys() {
        return node.entries().keySet();
    }

    public int getInt(String key, int fallback) {
        DataNode value = value(key);
        return value == null ? fallback : read(key, () -> Values.intOf(value));
    }

    public long getLong(String key, long fallback) {
        DataNode value = value(key);
        return value == null ? fallback : read(key, () -> value.asNumber().longValue());
    }

    public double getDouble(String key, double fallback) {
        DataNode value = value(key);
        return value == null ? fallback : read(key, () -> value.asNumber().doubleValue());
    }

    public boolean getBoolean(String key, boolean fallback) {
        DataNode value = value(key);
        return value == null ? fallback : read(key, value::asBoolean);
    }

    public String getString(String key, String fallback) {
        DataNode value = value(key);
        return value == null ? fallback : read(key, value::asString);
    }

    /**
     * The nested object, or {@link #EMPTY} if the key is missing.
     */
    public DataObject getObject(String key) {
        DataNode value = value(key);
        if (value == null) {
            return EMPTY;
        }
        if (!value.isObject()) {
            throw new DataException("\"" + key + "\" must be an object but found " + value);
        }
        return new DataObject(value, registry);
    }

    /**
     * The values as a list. A single value counts as a list of one, and a missing key as an empty list.
     */
    public <T> List<T> getList(String key, Class<T> type) {
        DataNode value = value(key);
        if (value == null) {
            return List.of();
        }
        List<T> values = new ArrayList<>();
        for (DataNode element : value.elementsOrSelf()) {
            values.add(parse(key, element, type));
        }
        return List.copyOf(values);
    }

    /**
     * The value parsed with the spec of {@code type}, or null if the key is missing.
     */
    public <T> T get(String key, Class<T> type) {
        return get(key, type, null);
    }

    public <T> T get(String key, Class<T> type, T fallback) {
        DataNode value = value(key);
        return value == null ? fallback : parse(key, value, type);
    }

    private DataNode value(String key) {
        DataNode value = KeyedFormat.find(index, key);
        return value == null || value.isNull() ? null : value;
    }

    private <T> T parse(String key, DataNode value, Class<T> type) {
        SpecRegistry specs = registry != null ? registry : EmpiricCore.specs();
        try {
            return specs.spec(type).read(TreeDataBuffer.reader(value), specs.context(Encoding.KEYED));
        } catch (DataException e) {
            throw new DataException("\"" + key + "\": " + e.getMessage(), e);
        }
    }

    private static <T> T read(String key, Supplier<T> reader) {
        try {
            return reader.get();
        } catch (DataException e) {
            throw new DataException("\"" + key + "\": " + e.getMessage(), e);
        }
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof DataObject other && node.equals(other.node);
    }

    @Override
    public int hashCode() {
        return node.hashCode();
    }

    @Override
    public String toString() {
        return node.toString();
    }
}
