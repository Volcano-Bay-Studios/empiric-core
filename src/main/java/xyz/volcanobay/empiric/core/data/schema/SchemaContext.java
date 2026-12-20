package xyz.volcanobay.empiric.core.data.schema;

import xyz.volcanobay.empiric.core.data.DataContext;
import xyz.volcanobay.empiric.core.data.Spec;
import xyz.volcanobay.empiric.core.data.tree.DataNode;
import xyz.volcanobay.empiric.core.data.tree.TreeDataBuffer;

import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Builds one {@link SchemaDocument}. Specs describe the specs they hold through {@link #describe}, which turns a spec
 * that contains itself into a {@link Schema.Named} definition.
 */
public final class SchemaContext {

    private final DataContext data;
    private final Map<Spec<?>, String> active = new IdentityHashMap<>();
    private final Map<String, Schema> definitions = new LinkedHashMap<>();
    private int nextName;

    public SchemaContext(DataContext data) {
        this.data = data;
    }

    /**
     * Describes a spec and everything it holds as one document. {@code data} is the context values are written with,
     * normally a keyed one.
     */
    public static SchemaDocument document(Spec<?> spec, DataContext data) {
        SchemaContext context = new SchemaContext(data);
        return context.finish(context.describe(spec));
    }

    /**
     * A document of {@code root} with the definitions this context made.
     */
    public SchemaDocument finish(Schema root) {
        return new SchemaDocument(root, definitions);
    }

    public DataContext data() {
        return data;
    }

    /**
     * The schema of a spec held by the one being described. Null gives {@link Schema#RAW}.
     */
    public Schema describe(Spec<?> spec) {
        if (spec == null) {
            return Schema.RAW;
        }
        String recursive = active.get(spec);
        if (recursive != null) {
            if (recursive.isEmpty()) {
                recursive = "type" + nextName++;
                active.put(spec, recursive);
            }
            return new Schema.Named(recursive);
        }
        active.put(spec, "");
        Schema schema;
        String name;
        try {
            schema = spec.describe(this);
        } finally {
            name = active.remove(spec);
        }
        if (name == null || name.isEmpty()) {
            return schema;
        }
        definitions.put(name, schema);
        return new Schema.Named(name);
    }

    /**
     * A value as the spec writes it, or null if that fails.
     */
    public <T> DataNode write(Spec<T> spec, T value) {
        if (value == null) {
            return null;
        }
        try {
            TreeDataBuffer buffer = TreeDataBuffer.writer();
            spec.write(buffer, value, data);
            return buffer.result();
        } catch (RuntimeException e) {
            return null;
        }
    }
}
