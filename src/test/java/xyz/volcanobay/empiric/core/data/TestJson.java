package xyz.volcanobay.empiric.core.data;

import xyz.volcanobay.empiric.core.data.spec.DefaultSpecs;
import xyz.volcanobay.empiric.core.data.tree.DataNode;
import xyz.volcanobay.empiric.core.data.tree.TreeDataBuffer;

public final class TestJson {

    private final String text;
    private int position;

    private TestJson(String text) {
        this.text = text;
    }

    public static SpecRegistry specs() {
        SpecRegistry registry = new SpecRegistry();
        DefaultSpecs.register(registry);
        return registry;
    }

    /**
     * Parses JSON where single quotes can stand in for double quotes.
     */
    public static DataNode parse(String text) {
        TestJson parser = new TestJson(text);
        DataNode node = parser.value();
        parser.skip();
        if (parser.position != text.length()) {
            throw new IllegalArgumentException("Trailing text at " + parser.position);
        }
        return node;
    }

    public static <T> T read(SpecRegistry registry, Class<T> type, String json) {
        return read(registry, type, parse(json));
    }

    public static <T> T read(SpecRegistry registry, Class<T> type, DataNode node) {
        return registry.spec(type).read(TreeDataBuffer.reader(node), registry.context(Encoding.KEYED));
    }

    public static <T> DataNode write(SpecRegistry registry, Class<T> type, T value) {
        TreeDataBuffer buffer = TreeDataBuffer.writer();
        registry.spec(type).write(buffer, value, registry.context(Encoding.KEYED));
        return buffer.result();
    }

    public static <T> T packedRoundTrip(SpecRegistry registry, Class<T> type, T value) {
        ByteArrayDataBuffer buffer = new ByteArrayDataBuffer();
        registry.spec(type).write(buffer, value, registry.context(Encoding.PACKED));
        return registry.spec(type).read(new ByteArrayDataBuffer(buffer.toByteArray()), registry.context(Encoding.PACKED));
    }

    private void skip() {
        while (position < text.length() && Character.isWhitespace(text.charAt(position))) {
            position++;
        }
    }

    private DataNode value() {
        skip();
        char c = text.charAt(position);
        if (c == '{') {
            position++;
            DataNode object = DataNode.object();
            skip();
            if (text.charAt(position) == '}') {
                position++;
                return object;
            }
            while (true) {
                skip();
                String key = string();
                skip();
                position++;
                object.put(key, value());
                skip();
                if (text.charAt(position++) == '}') {
                    return object;
                }
            }
        }
        if (c == '[') {
            position++;
            DataNode array = DataNode.array();
            skip();
            if (text.charAt(position) == ']') {
                position++;
                return array;
            }
            while (true) {
                array.add(value());
                skip();
                if (text.charAt(position++) == ']') {
                    return array;
                }
            }
        }
        if (c == '"' || c == '\'') {
            return DataNode.of(string());
        }
        int start = position;
        while (position < text.length() && ",]} \n".indexOf(text.charAt(position)) < 0) {
            position++;
        }
        String word = text.substring(start, position);
        switch (word) {
            case "true" -> {
                return DataNode.of(true);
            }
            case "false" -> {
                return DataNode.of(false);
            }
            case "null" -> {
                return DataNode.NULL;
            }
            default -> {
                if (word.contains(".") || word.contains("e") || word.contains("E")) {
                    return DataNode.of(Double.parseDouble(word));
                }
                return DataNode.of(Long.parseLong(word));
            }
        }
    }

    private String string() {
        char quote = text.charAt(position++);
        int start = position;
        while (text.charAt(position) != quote) {
            position++;
        }
        return text.substring(start, position++);
    }
}
