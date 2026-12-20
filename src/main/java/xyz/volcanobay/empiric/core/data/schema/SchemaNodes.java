package xyz.volcanobay.empiric.core.data.schema;

import xyz.volcanobay.empiric.core.data.DataException;
import xyz.volcanobay.empiric.core.data.tree.DataNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Writes schemas as JSON and reads them back, so a server can send them to clients.
 */
public final class SchemaNodes {

    private SchemaNodes() {
    }

    public static DataNode write(Schema schema) {
        DataNode node = DataNode.object();
        switch (schema) {
            case Schema.Raw raw -> {
                node.put("kind", DataNode.of("raw"));
                putFormat(node, raw.format());
            }
            case Schema.Bool bool -> node.put("kind", DataNode.of("bool"));
            case Schema.Num num -> {
                node.put("kind", DataNode.of("num"));
                node.put("integer", DataNode.of(num.integer()));
                if (Double.isFinite(num.min())) {
                    node.put("min", DataNode.of(num.min()));
                }
                if (Double.isFinite(num.max())) {
                    node.put("max", DataNode.of(num.max()));
                }
            }
            case Schema.Text text -> {
                node.put("kind", DataNode.of("text"));
                putFormat(node, text.format());
            }
            case Schema.Ref ref -> {
                node.put("kind", DataNode.of("ref"));
                node.put("registry", DataNode.of(ref.registry()));
                if (ref.tags()) {
                    node.put("tags", DataNode.of(true));
                }
            }
            case Schema.RefOr refOr -> {
                node.put("kind", DataNode.of("ref_or"));
                node.put("registry", DataNode.of(refOr.registry()));
                node.put("inline", write(refOr.inline()));
            }
            case Schema.Choice choice -> {
                node.put("kind", DataNode.of("choice"));
                node.put("values", strings(choice.values()));
            }
            case Schema.ListOf list -> {
                node.put("kind", DataNode.of("list"));
                node.put("element", write(list.element()));
                if (list.unique()) {
                    node.put("unique", DataNode.of(true));
                }
            }
            case Schema.MapOf map -> {
                node.put("kind", DataNode.of("map"));
                node.put("key", write(map.key()));
                node.put("value", write(map.value()));
            }
            case Schema.Nullable nullable -> {
                node.put("kind", DataNode.of("nullable"));
                node.put("inner", write(nullable.inner()));
            }
            case Schema.Tuple tuple -> {
                node.put("kind", DataNode.of("tuple"));
                DataNode parts = DataNode.array();
                for (Schema part : tuple.parts()) {
                    parts.add(write(part));
                }
                node.put("parts", parts);
            }
            case Schema.Obj object -> {
                node.put("kind", DataNode.of("object"));
                node.put("name", DataNode.of(object.name()));
                if (!object.doc().isEmpty()) {
                    node.put("doc", DataNode.of(object.doc()));
                }
                DataNode fields = DataNode.array();
                for (Schema.Field field : object.fields()) {
                    fields.add(writeField(field));
                }
                node.put("fields", fields);
                if (object.extra() != null) {
                    node.put("extra", write(object.extra()));
                }
                if (object.defaults() != null) {
                    node.put("defaults", object.defaults().copy());
                }
            }
            case Schema.Variants variants -> {
                node.put("kind", DataNode.of("variants"));
                DataNode byId = DataNode.object();
                variants.byId().forEach((id, variant) -> byId.put(id, write(variant)));
                node.put("variants", byId);
            }
            case Schema.Named named -> {
                node.put("kind", DataNode.of("named"));
                node.put("name", DataNode.of(named.name()));
            }
        }
        return node;
    }

    /**
     * @throws DataException if the node isn't a schema {@link #write} wrote
     */
    public static Schema read(DataNode node) {
        if (node == null || !node.isObject()) {
            throw new DataException("Expected a schema but found " + node);
        }
        String kind = node.getString("kind", "");
        return switch (kind) {
            case "raw" -> new Schema.Raw(node.getString("format", ""));
            case "bool" -> Schema.BOOL;
            case "num" -> new Schema.Num(node.getBoolean("integer", false), number(node, "min", Double.NEGATIVE_INFINITY), number(node, "max", Double.POSITIVE_INFINITY));
            case "text" -> new Schema.Text(node.getString("format", ""));
            case "ref" -> new Schema.Ref(node.getString("registry", ""), node.getBoolean("tags", false));
            case "ref_or" -> new Schema.RefOr(node.getString("registry", ""), read(node.get("inline")));
            case "choice" -> new Schema.Choice(node.getStrings("values"));
            case "list" -> new Schema.ListOf(read(node.get("element")), node.getBoolean("unique", false));
            case "map" -> new Schema.MapOf(read(node.get("key")), read(node.get("value")));
            case "nullable" -> new Schema.Nullable(read(node.get("inner")));
            case "tuple" -> new Schema.Tuple(readAll(node.get("parts")));
            case "object" -> readObject(node);
            case "variants" -> readVariants(node);
            case "named" -> new Schema.Named(node.getString("name", ""));
            default -> throw new DataException("Unknown schema kind \"" + kind + "\"");
        };
    }

    private static void putFormat(DataNode node, String format) {
        if (!format.isEmpty()) {
            node.put("format", DataNode.of(format));
        }
    }

    private static DataNode strings(List<String> values) {
        DataNode array = DataNode.array();
        for (String value : values) {
            array.add(DataNode.of(value));
        }
        return array;
    }

    private static double number(DataNode node, String key, double fallback) {
        DataNode value = node.get(key);
        return value == null ? fallback : value.asNumber().doubleValue();
    }

    private static List<Schema> readAll(DataNode array) {
        List<Schema> schemas = new ArrayList<>();
        if (array != null && array.isArray()) {
            for (DataNode element : array.elements()) {
                schemas.add(read(element));
            }
        }
        return schemas;
    }

    private static DataNode writeField(Schema.Field field) {
        DataNode node = DataNode.object();
        node.put("id", DataNode.of(field.id()));
        if (!field.aliases().isEmpty()) {
            node.put("aliases", strings(field.aliases()));
        }
        node.put("schema", write(field.schema()));
        if (!field.doc().isEmpty()) {
            node.put("doc", DataNode.of(field.doc()));
        }
        return node;
    }

    private static Schema readObject(DataNode node) {
        List<Schema.Field> fields = new ArrayList<>();
        DataNode written = node.get("fields");
        if (written != null && written.isArray()) {
            for (DataNode field : written.elements()) {
                List<String> aliases = field.get("aliases") == null ? List.of() : field.getStrings("aliases");
                fields.add(new Schema.Field(field.getString("id", ""), aliases, read(field.get("schema")), field.getString("doc", "")));
            }
        }
        DataNode extra = node.get("extra");
        DataNode defaults = node.get("defaults");
        return new Schema.Obj(node.getString("name", ""), node.getString("doc", ""), fields, extra == null ? null : read(extra), defaults == null ? null : defaults.copy());
    }

    private static Schema readVariants(DataNode node) {
        Map<String, Schema> byId = new LinkedHashMap<>();
        DataNode written = node.get("variants");
        if (written != null && written.isObject()) {
            written.entries().forEach((id, variant) -> byId.put(id, read(variant)));
        }
        return new Schema.Variants(byId);
    }
}
