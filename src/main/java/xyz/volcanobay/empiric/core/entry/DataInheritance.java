package xyz.volcanobay.empiric.core.entry;

import xyz.volcanobay.empiric.core.data.DataException;
import xyz.volcanobay.empiric.core.data.tree.DataNode;

import java.util.*;

/**
 * Resolves {@code parent} and {@code abstract} keys across the files of one data entry type.
 */
public final class DataInheritance {

    public static final String PARENT = "parent";
    public static final String ABSTRACT = "abstract";

    private final Map<String, DataNode> sources;
    private final Map<String, DataNode> resolved = new HashMap<>();
    private final Map<String, Exception> errors = new LinkedHashMap<>();
    private final Set<String> resolving = new HashSet<>();

    private DataInheritance(Map<String, DataNode> sources) {
        this.sources = sources;
    }

    /**
     * Resolves every file. A file's parents are merged in the order listed, then the file itself on top. Objects merge
     * key by key, lists of objects with an {@code id} merge by id (see {@link #merge}), anything else replaces, and a
     * {@code null} value removes the key. {@code abstract} isn't inherited.
     * The resolved nodes still hold {@code abstract} but no {@code parent}.
     */
    public static Result resolve(Map<String, DataNode> sources) {
        DataInheritance inheritance = new DataInheritance(sources);
        Map<String, DataNode> nodes = new TreeMap<>();
        for (String id : sources.keySet()) {
            try {
                nodes.put(id, inheritance.resolve(id));
            } catch (RuntimeException e) {
                inheritance.errors.put(id, e);
            }
        }
        return new Result(nodes, inheritance.errors);
    }

    /**
     * The parent ids a file names, made absolute. A parent without a namespace takes the file's own.
     */
    public static List<String> parents(String id, DataNode node) {
        if (!node.isObject()) {
            return List.of();
        }
        DataNode parent = node.get(PARENT);
        if (parent == null || parent.isNull()) {
            return List.of();
        }
        List<String> parents = new ArrayList<>();
        for (DataNode each : parent.elementsOrSelf()) {
            parents.add(absolute(id, each.asString()));
        }
        return parents;
    }

    public static boolean isAbstract(DataNode node) {
        DataNode flag = node.isObject() ? node.get(ABSTRACT) : null;
        return flag != null && !flag.isNull() && flag.asBoolean();
    }

    private static String absolute(String id, String parent) {
        if (parent.indexOf(':') >= 0) {
            return parent;
        }
        int colon = id.indexOf(':');
        return colon < 0 ? parent : id.substring(0, colon + 1) + parent;
    }

    private DataNode resolve(String id) {
        DataNode done = resolved.get(id);
        if (done != null) {
            return done;
        }
        DataNode source = sources.get(id);
        if (source == null) {
            throw new DataException("Missing parent " + id);
        }
        if (!source.isObject()) {
            throw new DataException(id + " must be an object");
        }
        if (!resolving.add(id)) {
            throw new DataException("Parent cycle through " + id);
        }
        try {
            DataNode merged = DataNode.object();
            for (String parent : parents(id, source)) {
                DataNode inherited = resolve(parent).copy();
                inherited.remove(ABSTRACT);
                merge(merged, inherited);
            }
            DataNode own = source.copy();
            own.remove(PARENT);
            merge(merged, own);
            resolved.put(id, merged);
            return merged;
        } finally {
            resolving.remove(id);
        }
    }

    /**
     * Merges {@code top} into {@code base}, changing {@code base}. When both hold a list whose elements are all objects
     * with an {@code id}, the lists merge by id. An element with an id the base has merges into that element, one with
     * {@code "remove": true} removes it, and the rest are added at the end.
     */
    public static void merge(DataNode base, DataNode top) {
        for (Map.Entry<String, DataNode> entry : top.entries().entrySet()) {
            DataNode value = entry.getValue();
            if (value.isNull()) {
                base.remove(entry.getKey());
                continue;
            }
            DataNode existing = base.get(entry.getKey());
            if (existing != null && existing.isObject() && value.isObject()) {
                merge(existing, value);
            } else if (existing != null && byId(existing) && byId(value)) {
                mergeById(existing, value);
            } else {
                base.put(entry.getKey(), value.copy());
            }
        }
    }

    private static boolean byId(DataNode list) {
        if (!list.isArray()) {
            return false;
        }
        for (DataNode element : list.elements()) {
            DataNode id = element.isObject() ? element.get("id") : null;
            if (id == null || id.kind() != DataNode.Kind.STRING) {
                return false;
            }
        }
        return true;
    }

    private static void mergeById(DataNode base, DataNode top) {
        List<DataNode> elements = base.elements();
        for (DataNode element : top.elements()) {
            String id = element.get("id").asString();
            int at = -1;
            for (int i = 0; i < elements.size(); i++) {
                if (elements.get(i).get("id").asString().equals(id)) {
                    at = i;
                    break;
                }
            }
            if (element.getBoolean("remove", false)) {
                if (at >= 0) {
                    elements.remove(at);
                }
            } else if (at >= 0) {
                merge(elements.get(at), element);
            } else {
                elements.add(element.copy());
            }
        }
    }

    /**
     * @param nodes  resolved nodes by file id, for the files that resolved
     * @param errors files that couldn't, from a missing parent, a cycle or a file that isn't an object
     */
    public record Result(Map<String, DataNode> nodes, Map<String, Exception> errors) {
    }
}
