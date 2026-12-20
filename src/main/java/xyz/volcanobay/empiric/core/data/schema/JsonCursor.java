package xyz.volcanobay.empiric.core.data.schema;

import java.util.ArrayList;
import java.util.List;

/**
 * Finds where a cursor sits inside JSON text that may be unfinished or invalid, and which part of a {@link Schema} that
 * place belongs to. It never throws on bad text.
 */
public final class JsonCursor {

    private JsonCursor() {
    }

    /**
     * Where the cursor is.
     *
     * @param path    the object keys and array indices from the root. For a key position this is the object the key goes
     *                in. For a value position it includes the key or index of the value itself.
     * @param key     true if a key of an object is being written
     * @param partial the text of the key or value written before the cursor, without its opening quote
     * @param tags    one entry per path entry, holding the first string of the array the entry is an element after the
     *                first of, or null. A variant is written as {@code ["kind", value]}, so this tells the kind.
     */
    public record Result(List<String> path, boolean key, String partial, List<String> tags) {

        public Result(List<String> path, boolean key, String partial) {
            this(path, key, partial, nulls(path.size()));
        }
    }

    private static List<String> nulls(int size) {
        List<String> list = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            list.add(null);
        }
        return list;
    }

    private static final class Frame {

        final boolean object;
        final String segment;
        final String tag;
        String key;
        boolean afterColon;
        int index;
        String firstString;

        Frame(boolean object, String segment, String tag) {
            this.object = object;
            this.segment = segment;
            this.tag = tag;
        }

        String childSegment() {
            return object ? key : String.valueOf(index);
        }

        String childTag() {
            return !object && index > 0 ? firstString : null;
        }
    }

    /**
     * Reads the text before {@code cursor}. The cursor is clamped to the text.
     */
    public static Result at(String text, int cursor) {
        int end = Math.max(0, Math.min(cursor, text.length()));
        List<Frame> stack = new ArrayList<>();
        int i = 0;
        while (i < end) {
            char character = text.charAt(i);
            Frame top = stack.isEmpty() ? null : stack.getLast();
            switch (character) {
                case '{', '[' -> {
                    String segment = top == null ? null : top.childSegment();
                    String tag = top == null ? null : top.childTag();
                    stack.add(new Frame(character == '{', segment, tag));
                }
                case '}', ']' -> {
                    if (!stack.isEmpty()) {
                        stack.removeLast();
                    }
                }
                case ':' -> {
                    if (top != null && top.object) {
                        top.afterColon = true;
                    }
                }
                case ',' -> {
                    if (top != null) {
                        if (top.object) {
                            top.afterColon = false;
                            top.key = null;
                        } else {
                            top.index++;
                        }
                    }
                }
                case '"' -> {
                    StringBuilder content = new StringBuilder();
                    int j = i + 1;
                    boolean closed = false;
                    while (j < end) {
                        char inner = text.charAt(j);
                        if (inner == '\\' && j + 1 < end) {
                            content.append(text.charAt(j + 1));
                            j += 2;
                            continue;
                        }
                        if (inner == '"') {
                            closed = true;
                            break;
                        }
                        content.append(inner);
                        j++;
                    }
                    if (!closed) {
                        return result(stack, content.toString());
                    }
                    if (top != null) {
                        if (top.object && !top.afterColon) {
                            top.key = content.toString();
                        } else if (!top.object && top.index == 0) {
                            top.firstString = content.toString();
                        }
                    }
                    i = j;
                }
                default -> {
                }
            }
            i++;
        }
        int start = end;
        while (start > 0 && isBareCharacter(text.charAt(start - 1))) {
            start--;
        }
        return result(stack, text.substring(start, end));
    }

    private static boolean isBareCharacter(char character) {
        return Character.isLetterOrDigit(character) || character == '_' || character == ':' || character == '.' || character == '#' || character == '/' || character == '-';
    }

    private static Result result(List<Frame> stack, String partial) {
        List<String> path = new ArrayList<>();
        List<String> tags = new ArrayList<>();
        for (Frame frame : stack) {
            if (frame.segment != null) {
                path.add(frame.segment);
                tags.add(frame.tag);
            }
        }
        if (stack.isEmpty()) {
            return new Result(path, false, partial, tags);
        }
        Frame top = stack.getLast();
        if (top.object && !top.afterColon) {
            return new Result(path, true, partial, tags);
        }
        if (top.object && top.key == null) {
            return new Result(path, false, partial, tags);
        }
        path.add(top.childSegment());
        tags.add(top.childTag());
        return new Result(path, false, partial, tags);
    }

    /**
     * The keys already written in the object the cursor is directly inside, not counting the key being typed. Empty if
     * the cursor is not in an object.
     */
    public static List<String> keysAround(String text, int cursor) {
        int end = Math.max(0, Math.min(cursor, text.length()));
        List<Integer> opens = new ArrayList<>();
        int i = 0;
        while (i < end) {
            char character = text.charAt(i);
            if (character == '{' || character == '[') {
                opens.add(i);
            } else if ((character == '}' || character == ']') && !opens.isEmpty()) {
                opens.removeLast();
            } else if (character == '"') {
                i = stringEnd(text, i);
            }
            i++;
        }
        List<String> keys = new ArrayList<>();
        if (opens.isEmpty() || text.charAt(opens.getLast()) != '{') {
            return keys;
        }
        int depth = 0;
        i = opens.getLast() + 1;
        while (i < text.length() && depth >= 0) {
            char character = text.charAt(i);
            if (character == '{' || character == '[') {
                depth++;
            } else if (character == '}' || character == ']') {
                depth--;
            } else if (character == '"') {
                int close = stringEnd(text, i);
                int next = close + 1;
                while (next < text.length() && Character.isWhitespace(text.charAt(next))) {
                    next++;
                }
                boolean typing = end > i && end <= close;
                if (depth == 0 && !typing && next < text.length() && text.charAt(next) == ':') {
                    keys.add(unescape(text.substring(i + 1, Math.min(close, text.length()))));
                }
                i = close;
            }
            i++;
        }
        return keys;
    }

    private static int stringEnd(String text, int open) {
        int j = open + 1;
        while (j < text.length()) {
            char inner = text.charAt(j);
            if (inner == '\\') {
                j += 2;
                continue;
            }
            if (inner == '"') {
                return j;
            }
            j++;
        }
        return text.length();
    }

    private static String unescape(String raw) {
        return raw.replace("\\\"", "\"").replace("\\\\", "\\");
    }

    /**
     * The schema at a path, or null if the path leaves what the schema describes. Named schemas are followed and a
     * nullable one gives its inner schema.
     */
    public static Schema schemaAt(SchemaDocument document, List<String> path) {
        return schemaAt(document, path, nulls(path.size()));
    }

    /**
     * Like {@link #schemaAt(SchemaDocument, List)}, with the {@link Result#tags} that pick the kind of a variant.
     */
    public static Schema schemaAt(SchemaDocument document, List<String> path, List<String> tags) {
        Schema schema = unwrap(document, document.root());
        for (int i = 0; i < path.size() && schema != null; i++) {
            schema = child(document, schema, path.get(i), i < tags.size() ? tags.get(i) : null);
        }
        return schema;
    }

    private static Schema unwrap(SchemaDocument document, Schema schema) {
        Schema current = document.resolve(schema);
        while (current instanceof Schema.Nullable nullable) {
            current = document.resolve(nullable.inner());
        }
        return current;
    }

    /**
     * The schema of the child at {@code segment} of an already resolved schema, or null if it has none there. Named and
     * nullable schemas are followed. {@code tag} picks the kind of a variant and may be null.
     */
    public static Schema child(SchemaDocument document, Schema schema, String segment, String tag) {
        Schema next = null;
        switch (schema) {
            case Schema.Obj object -> {
                for (Schema.Field field : object.fields()) {
                    if (field.id().equals(segment) || field.aliases().contains(segment)) {
                        next = field.schema();
                        break;
                    }
                }
                if (next == null) {
                    next = object.extra();
                }
            }
            case Schema.ListOf list -> next = list.element();
            case Schema.MapOf map -> next = map.value();
            case Schema.Tuple tuple -> {
                int index = parseIndex(segment);
                if (index >= 0 && index < tuple.parts().size()) {
                    next = tuple.parts().get(index);
                }
            }
            case Schema.Variants variants -> {
                if (segment.equals("0")) {
                    next = new Schema.Choice(List.copyOf(variants.byId().keySet()));
                } else if (segment.equals("1") && tag != null) {
                    next = variants.byId().get(tag);
                }
            }
            case Schema.RefOr refOr -> next = child(document, document.resolve(refOr.inline()), segment, tag);
            default -> {
            }
        }
        return next == null ? null : unwrap(document, next);
    }

    private static int parseIndex(String segment) {
        try {
            return Integer.parseInt(segment);
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
