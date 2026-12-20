package xyz.volcanobay.empiric.core.data.layout;

import xyz.volcanobay.empiric.core.data.DataBuffer;
import xyz.volcanobay.empiric.core.data.DataContext;
import xyz.volcanobay.empiric.core.data.KeyedData;
import xyz.volcanobay.empiric.core.data.tree.DataNode;
import xyz.volcanobay.empiric.core.data.tree.TreeDataBuffer;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class KeyedFormat {

    private KeyedFormat() {
    }

    public static Map<String, FieldIO> index(FieldIO[] fields) {
        Map<String, FieldIO> byId = new HashMap<>();
        for (FieldIO field : fields) {
            byId.put(field.id(), field);
            for (String alias : field.layout().aliases()) {
                byId.put(alias, field);
            }
        }
        for (FieldIO field : fields) {
            byId.putIfAbsent(normalize(field.id()), field);
            for (String alias : field.layout().aliases()) {
                byId.putIfAbsent(normalize(alias), field);
            }
        }
        return byId;
    }

    /**
     * Lowercases a key and drops {@code _} and {@code -}, so {@code script_fraction} and {@code scriptFraction} match.
     */
    public static String normalize(String key) {
        StringBuilder builder = new StringBuilder(key.length());
        for (int i = 0; i < key.length(); i++) {
            char character = key.charAt(i);
            if (character != '_' && character != '-') {
                builder.append(Character.toLowerCase(character));
            }
        }
        return builder.toString();
    }

    /**
     * A copy of the map that also holds every key in its normalized form, for use with {@link #find}.
     */
    public static <V> Map<String, V> indexKeys(Map<String, V> raw) {
        Map<String, V> indexed = new HashMap<>(raw);
        for (Map.Entry<String, V> entry : raw.entrySet()) {
            indexed.putIfAbsent(normalize(entry.getKey()), entry.getValue());
        }
        return indexed;
    }

    /**
     * Finds the value for a key, trying the exact key first and then its normalized form.
     */
    public static <V> V find(Map<String, V> byKey, String key) {
        V found = byKey.get(key);
        return found != null ? found : byKey.get(normalize(key));
    }

    public static List<String> problems(DataBuffer buffer, DataContext context) {
        return buffer.structured() ? context.get(DataContext.PROBLEMS) : null;
    }

    public static String path(DataContext context, String key) {
        String parent = context.get(DataContext.PATH);
        return parent == null || parent.isEmpty() ? key : parent + "." + key;
    }

    public static void report(List<String> problems, String path, RuntimeException exception) {
        problems.add(path + ": " + exception.getMessage());
    }

    public static int begin(DataBuffer buffer, String id) {
        buffer.putString(id);
        int position = buffer.writePosition();
        buffer.putInt(0);
        return position;
    }

    public static void end(DataBuffer buffer, int position) {
        buffer.patchInt(position, buffer.writePosition() - position - 4);
    }

    public static void write(DataBuffer buffer, Object owner, FieldIO[] fields, int version, DataContext context) {
        buffer.putVersion(version);
        buffer.beginObject(fields.length);
        for (FieldIO field : fields) {
            int marker = buffer.beginEntry(field.id());
            field.write(buffer, owner, context);
            buffer.endEntry(marker);
        }
        buffer.endObject();
    }

    public static void read(DataBuffer buffer, Object owner, Map<String, FieldIO> byId, Class<?> type, int version, DataContext context) {
        int savedVersion = buffer.takeVersion();
        int count = buffer.takeObject();
        if (savedVersion < version && context.registry().hasFixers(type)) {
            KeyedData data = new KeyedData(buffer, context, savedVersion);
            for (int i = 0; i < count; i++) {
                if (buffer.structured()) {
                    DataBuffer.Entry entry = buffer.takeEntry();
                    data.put(entry.key(), buffer.takeNode());
                    buffer.finishEntry(entry);
                } else {
                    String id = buffer.takeString();
                    data.put(id, buffer.takeBytes(buffer.takeInt()));
                }
            }
            buffer.endObject();
            context.registry().fix(type, data, version);
            for (String id : data.ids()) {
                FieldIO field = byId.get(id);
                if (field != null) {
                    field.read(data.open(id), owner, context);
                }
            }
            return;
        }
        for (int i = 0; i < count; i++) {
            DataBuffer.Entry entry = buffer.takeEntry();
            FieldIO field = buffer.structured() ? find(byId, entry.key()) : byId.get(entry.key());
            if (field == null) {
                buffer.skipEntry(entry);
                continue;
            }
            List<String> problems = problems(buffer, context);
            if (problems == null) {
                field.read(buffer, owner, context);
                buffer.finishEntry(entry);
                continue;
            }
            String path = path(context, entry.key());
            DataNode node = buffer.takeNode();
            buffer.finishEntry(entry);
            try {
                field.read(TreeDataBuffer.reader(node), owner, context.with(DataContext.PATH, path));
            } catch (RuntimeException e) {
                report(problems, path, e);
            }
        }
        buffer.endObject();
    }
}
