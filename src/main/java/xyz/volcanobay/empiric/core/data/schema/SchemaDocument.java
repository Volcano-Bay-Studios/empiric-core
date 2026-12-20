package xyz.volcanobay.empiric.core.data.schema;

import xyz.volcanobay.empiric.core.data.DataException;
import xyz.volcanobay.empiric.core.data.tree.DataNode;

import java.util.*;

/**
 * A schema with the definitions its {@link Schema.Named} parts point to.
 */
public record SchemaDocument(Schema root, Map<String, Schema> definitions) {

    public SchemaDocument {
        definitions = Collections.unmodifiableMap(new LinkedHashMap<>(definitions));
    }

    public SchemaDocument(Schema root) {
        this(root, Map.of());
    }

    /**
     * The schema a named one stands for, or the schema itself if it isn't named.
     */
    public Schema resolve(Schema schema) {
        Set<String> seen = new HashSet<>();
        while (schema instanceof Schema.Named named) {
            if (!seen.add(named.name())) {
                return Schema.RAW;
            }
            Schema found = definitions.get(named.name());
            schema = found == null ? Schema.RAW : found;
        }
        return schema;
    }

    /**
     * The document with an object root that has {@code fields} added at the end, or replaced if a field has the same id.
     *
     * @throws DataException if the root isn't an object
     */
    public SchemaDocument withFields(List<Schema.Field> fields) {
        if (!(resolve(root) instanceof Schema.Obj object)) {
            throw new DataException("Only an object schema can have fields added, not " + root);
        }
        List<Schema.Field> merged = new ArrayList<>(object.fields());
        for (Schema.Field field : fields) {
            merged.removeIf(existing -> existing.id().equals(field.id()));
            merged.add(field);
        }
        return new SchemaDocument(new Schema.Obj(object.name(), object.doc(), merged, object.extra(), object.defaults()), definitions);
    }

    public DataNode toNode() {
        DataNode node = DataNode.object();
        node.put("root", SchemaNodes.write(root));
        DataNode written = DataNode.object();
        definitions.forEach((name, schema) -> written.put(name, SchemaNodes.write(schema)));
        node.put("definitions", written);
        return node;
    }

    /**
     * @throws DataException if the node isn't a document {@link #toNode} wrote
     */
    public static SchemaDocument fromNode(DataNode node) {
        if (!node.isObject() || node.get("root") == null) {
            throw new DataException("Expected a schema document but found " + node);
        }
        Map<String, Schema> definitions = new LinkedHashMap<>();
        DataNode written = node.get("definitions");
        if (written != null && written.isObject()) {
            written.entries().forEach((name, schema) -> definitions.put(name, SchemaNodes.read(schema)));
        }
        return new SchemaDocument(SchemaNodes.read(node.get("root")), definitions);
    }
}
