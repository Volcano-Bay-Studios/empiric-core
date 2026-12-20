package xyz.volcanobay.empiric.core.data.tree;

import xyz.volcanobay.empiric.core.data.DataException;

import java.util.*;

public final class DataNode {

    public static final DataNode NULL = new DataNode(Kind.NULL, null, null, null);

    private final Kind kind;
    private final Object value;
    private final Map<String, DataNode> entries;
    private final List<DataNode> elements;

    private DataNode(Kind kind, Object value, Map<String, DataNode> entries, List<DataNode> elements) {
        this.kind = kind;
        this.value = value;
        this.entries = entries;
        this.elements = elements;
    }

    public static DataNode object() {
        return new DataNode(Kind.OBJECT, null, new LinkedHashMap<>(), null);
    }

    public static DataNode array() {
        return new DataNode(Kind.ARRAY, null, null, new ArrayList<>());
    }

    public static DataNode array(List<DataNode> elements) {
        return new DataNode(Kind.ARRAY, null, null, new ArrayList<>(elements));
    }

    public static DataNode of(String value) {
        return new DataNode(Kind.STRING, value, null, null);
    }

    public static DataNode of(boolean value) {
        return new DataNode(Kind.BOOLEAN, value, null, null);
    }

    public static DataNode of(long value) {
        return new DataNode(Kind.NUMBER, value, null, null);
    }

    public static DataNode of(double value) {
        return new DataNode(Kind.NUMBER, value, null, null);
    }

    public static DataNode of(Number value) {
        return new DataNode(Kind.NUMBER, value, null, null);
    }

    public Kind kind() {
        return kind;
    }

    public boolean isObject() {
        return kind == Kind.OBJECT;
    }

    public boolean isArray() {
        return kind == Kind.ARRAY;
    }

    public boolean isNull() {
        return kind == Kind.NULL;
    }

    public Map<String, DataNode> entries() {
        require(Kind.OBJECT);
        return entries;
    }

    public List<DataNode> elements() {
        require(Kind.ARRAY);
        return elements;
    }

    public DataNode get(String key) {
        return entries().get(key);
    }

    public DataNode put(String key, DataNode node) {
        entries().put(key, node);
        return this;
    }

    public DataNode add(DataNode node) {
        elements().add(node);
        return this;
    }

    public DataNode remove(String key) {
        return entries().remove(key);
    }

    public String asString() {
        if (kind == Kind.STRING) {
            return (String) value;
        }
        if (kind == Kind.NUMBER || kind == Kind.BOOLEAN) {
            return String.valueOf(value);
        }
        throw new DataException("Expected a string but found " + this);
    }

    public Number asNumber() {
        if (kind == Kind.NUMBER) {
            return (Number) value;
        }
        if (kind == Kind.BOOLEAN) {
            return (Boolean) value ? 1 : 0;
        }
        if (kind == Kind.STRING) {
            String text = ((String) value).trim().replace("_", "");
            try {
                return Double.parseDouble(text);
            } catch (NumberFormatException e) {
                throw new DataException("Expected a number but found \"" + value + "\"");
            }
        }
        throw new DataException("Expected a number but found " + this);
    }

    public boolean asBoolean() {
        if (kind == Kind.BOOLEAN) {
            return (Boolean) value;
        }
        if (kind == Kind.NUMBER) {
            return ((Number) value).doubleValue() != 0;
        }
        if (kind == Kind.STRING) {
            return parseBoolean((String) value);
        }
        throw new DataException("Expected a boolean but found " + this);
    }

    private static boolean parseBoolean(String text) {
        switch (text.trim().toLowerCase()) {
            case "true", "yes", "on", "1" -> {
                return true;
            }
            case "false", "no", "off", "0" -> {
                return false;
            }
            default -> throw new DataException("Expected a boolean but found \"" + text + "\"");
        }
    }

    /**
     * The entry's text, or {@code fallback} if this isn't an object or the entry is missing or null.
     */
    public String getString(String key, String fallback) {
        DataNode value = kind == Kind.OBJECT ? entries.get(key) : null;
        return value == null || value.isNull() ? fallback : value.asString();
    }

    /**
     * The entry as a whole number, or {@code fallback} if this isn't an object or the entry is missing or null.
     */
    public long getNumber(String key, long fallback) {
        DataNode value = kind == Kind.OBJECT ? entries.get(key) : null;
        return value == null || value.isNull() ? fallback : value.asNumber().longValue();
    }

    /**
     * The entry as a boolean, or {@code fallback} if this isn't an object or the entry is missing or null.
     */
    public boolean getBoolean(String key, boolean fallback) {
        DataNode value = kind == Kind.OBJECT ? entries.get(key) : null;
        return value == null || value.isNull() ? fallback : value.asBoolean();
    }

    /**
     * The entry if it is an object, else null.
     */
    public DataNode getObject(String key) {
        DataNode value = kind == Kind.OBJECT ? entries.get(key) : null;
        return value != null && value.isObject() ? value : null;
    }

    /**
     * The texts in the entry if it is an array, else an empty list.
     */
    public List<String> getStrings(String key) {
        List<String> values = new ArrayList<>();
        DataNode list = kind == Kind.OBJECT ? entries.get(key) : null;
        if (list != null && list.isArray()) {
            for (DataNode element : list.elements) {
                values.add(element.asString());
            }
        }
        return values;
    }

    public Object rawValue() {
        return value;
    }

    public DataNode copy() {
        return switch (kind) {
            case OBJECT -> {
                DataNode copy = object();
                entries.forEach((key, node) -> copy.put(key, node.copy()));
                yield copy;
            }
            case ARRAY -> {
                DataNode copy = array();
                elements.forEach(node -> copy.add(node.copy()));
                yield copy;
            }
            default -> this;
        };
    }

    private void require(Kind expected) {
        if (kind != expected) {
            throw new DataException("Expected " + expected.name().toLowerCase() + " but found " + this);
        }
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof DataNode node) || node.kind != kind) {
            return false;
        }
        return switch (kind) {
            case OBJECT -> entries.equals(node.entries);
            case ARRAY -> elements.equals(node.elements);
            case NUMBER -> ((Number) value).doubleValue() == ((Number) node.value).doubleValue();
            default -> Objects.equals(value, node.value);
        };
    }

    @Override
    public int hashCode() {
        return switch (kind) {
            case OBJECT -> entries.hashCode();
            case ARRAY -> elements.hashCode();
            case NUMBER -> Double.hashCode(((Number) value).doubleValue());
            default -> Objects.hashCode(value);
        };
    }

    @Override
    public String toString() {
        return switch (kind) {
            case OBJECT -> entries.toString();
            case ARRAY -> elements.toString();
            case STRING -> "\"" + value + "\"";
            case NULL -> "null";
            default -> String.valueOf(value);
        };
    }

    public List<DataNode> elementsOrSelf() {
        return kind == Kind.ARRAY ? elements : Collections.singletonList(this);
    }

    public enum Kind {
        OBJECT,
        ARRAY,
        STRING,
        NUMBER,
        BOOLEAN,
        NULL
    }

    /**
     * The value at a path in a tree, or null when the path leads nowhere.
     */
    public static DataNode at(DataNode root, List<String> path) {
        DataNode current = root;
        for (String key : path) {
            if (current == null) {
                return null;
            }
            if (current.isObject()) {
                current = current.get(key);
            } else if (current.isArray() && isIndex(key)) {
                int index = Integer.parseInt(key);
                current = index < current.elements().size() ? current.elements().get(index) : null;
            } else {
                return null;
            }
        }
        return current;
    }

    /**
     * A copy of the list without the element at {@code index}. Other elements are copied as they are.
     */
    public static DataNode withoutElement(DataNode list, int index) {
        DataNode next = DataNode.array();
        List<DataNode> elements = list.elements();
        for (int i = 0; i < elements.size(); i++) {
            if (i != index) {
                next.add(elements.get(i).copy());
            }
        }
        return next;
    }

    /**
     * A copy of the tree with the value at the path replaced, creating objects on the way. A null value removes the key.
     */
    public static DataNode with(DataNode root, List<String> path, DataNode value) {
        DataNode copy = root == null || !(root.isObject() || root.isArray()) ? DataNode.object() : root.copy();
        if (path.isEmpty()) {
            return value == null ? DataNode.object() : value.copy();
        }
        DataNode current = copy;
        for (int i = 0; i < path.size() - 1; i++) {
            String key = path.get(i);
            DataNode next = childOf(current, key);
            if (next == null || !(next.isObject() || next.isArray())) {
                next = DataNode.object();
                putChild(current, key, next);
            }
            current = next;
        }
        String last = path.get(path.size() - 1);
        if (value == null) {
            if (current.isObject()) {
                current.remove(last);
            }
        } else {
            putChild(current, last, value.copy());
        }
        return copy;
    }

    private static DataNode childOf(DataNode node, String key) {
        if (node.isObject()) {
            return node.get(key);
        }
        if (node.isArray() && isIndex(key)) {
            int index = Integer.parseInt(key);
            return index < node.elements().size() ? node.elements().get(index) : null;
        }
        return null;
    }

    private static void putChild(DataNode node, String key, DataNode value) {
        if (node.isObject()) {
            node.put(key, value);
        } else if (node.isArray() && isIndex(key)) {
            int index = Integer.parseInt(key);
            List<DataNode> elements = node.elements();
            if (index < elements.size()) {
                elements.set(index, value);
            } else {
                node.add(value);
            }
        }
    }

    /**
     * A short text that stays the same while the tree keeps its structure and changes when keys or elements are added,
     * removed or change kind. With {@code tagged}, the first string of a two element array is part of it too.
     */
    public String shape(boolean tagged) {
        StringBuilder builder = new StringBuilder();
        appendShape(builder, this, tagged);
        return builder.toString();
    }

    private static void appendShape(StringBuilder builder, DataNode node, boolean tagged) {
        switch (node.kind()) {
            case OBJECT -> {
                builder.append('{');
                for (Map.Entry<String, DataNode> entry : node.entries().entrySet()) {
                    builder.append(entry.getKey()).append(':');
                    appendShape(builder, entry.getValue(), tagged);
                    builder.append(',');
                }
                builder.append('}');
            }
            case ARRAY -> {
                builder.append('[');
                List<DataNode> elements = node.elements();
                for (int i = 0; i < elements.size(); i++) {
                    DataNode element = elements.get(i);
                    if (tagged && i == 0 && element.kind() == Kind.STRING && elements.size() == 2) {
                        builder.append('"').append(element.asString()).append('"');
                    } else {
                        appendShape(builder, element, tagged);
                    }
                    builder.append(',');
                }
                builder.append(']');
            }
            default -> builder.append(node.kind().name().charAt(0));
        }
    }

    public static boolean isIndex(String key) {
        if (key.isEmpty()) {
            return false;
        }
        for (int i = 0; i < key.length(); i++) {
            if (!Character.isDigit(key.charAt(i))) {
                return false;
            }
        }
        return true;
    }
}
