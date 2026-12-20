package xyz.volcanobay.empiric.core.entry;

import xyz.volcanobay.empiric.core.data.*;
import xyz.volcanobay.empiric.core.data.schema.Schema;
import xyz.volcanobay.empiric.core.data.schema.SchemaContext;
import xyz.volcanobay.empiric.core.data.schema.SchemaDocument;
import xyz.volcanobay.empiric.core.data.spec.TypeSpecs;
import xyz.volcanobay.empiric.core.data.tree.DataNode;
import xyz.volcanobay.empiric.core.data.tree.TreeDataBuffer;

import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.function.Supplier;

public class DataEntryType<T> {

    private final String id;
    private final Class<T> type;
    private Supplier<T> defaults;
    private final Set<String> reserved;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final Map<String, ReservedField> reservedSchemas = new LinkedHashMap<>();
    private Spec<T> spec;
    private SpecRegistry specs;
    private T defaultValue;
    private volatile Map<String, DataEntry<T>> entries = Map.of();
    private volatile Map<String, List<String>> problems = Map.of();
    private volatile Map<String, DataNode> sources = Map.of();
    private volatile Map<String, DataNode> resolved = Map.of();
    private boolean inheritable;
    int index = -1;

    public DataEntryType(String id, Class<T> type, Supplier<T> defaults, String... reserved) {
        this.id = id;
        this.type = type;
        this.defaults = defaults;
        this.reserved = Set.of(reserved);
    }

    /**
     * A type whose defaults are made from the type itself. For a record they are its {@code DEFAULT} constant if it
     * declares one, and otherwise the default of each component. For a class they are a new instance from its no-arg
     * constructor.
     */
    public DataEntryType(String id, Class<T> type, String... reserved) {
        this(id, type, null, reserved);
    }

    void bind(SpecRegistry specs, int index) {
        this.specs = specs;
        this.spec = resolveSpec(specs, type);
        if (defaults == null) {
            this.defaults = TypeSpecs.defaults(specs, type);
        }
        this.index = index;
    }

    @SuppressWarnings("unchecked")
    private static <T> Spec<T> resolveSpec(SpecRegistry specs, Class<T> type) {
        if (type.isRecord()) {
            return specs.spec(type);
        }
        try {
            return specs.objectSpec(type);
        } catch (DataException e) {
            return specs.spec(type);
        }
    }

    public String id() {
        return id;
    }

    public Class<T> type() {
        return type;
    }

    public int index() {
        return index;
    }

    public String directory() {
        return id.substring(id.indexOf(':') + 1);
    }

    /**
     * Lets entries name a {@code parent} (an entry id, or a list of them) to inherit from, and be {@code abstract} so they
     * only serve as parents. A parent without a namespace takes the entry's own. Parents merge in order, objects key by
     * key, and a {@code null} value removes what a parent set. Abstract entries are left out of {@link #entries()}.
     * Call this before the first load.
     */
    public void setInheritable(boolean inheritable) {
        this.inheritable = inheritable;
    }

    public boolean isInheritable() {
        return inheritable;
    }

    public Set<String> reserved() {
        return reserved;
    }

    private record ReservedField(String doc, Function<SchemaContext, Schema> describer) {
    }

    /**
     * Describes a key to editors, in place of what the spec says if a field has that id. Use it for reserved keys,
     * which are otherwise left out of the schema, and for fields whose spec can't say enough, such as a map keyed by
     * module type. {@code describer} runs each time {@link #schema()} is built, so it may list things registered later.
     */
    public void describeKey(String key, String doc, Function<SchemaContext, Schema> describer) {
        reservedSchemas.put(key, new ReservedField(doc, describer));
    }

    /**
     * What an entry file of this type looks like, for editors. It is the type's spec, with {@code parent} and
     * {@code abstract} when the type {@link #isInheritable()}, and the keys given to {@link #describeKey}.
     * The root object's defaults are the type's defaults.
     */
    public SchemaDocument schema() {
        checkBound();
        SchemaContext context = new SchemaContext(specs.context(Encoding.KEYED));
        SchemaDocument document = context.finish(context.describe(spec));
        if (!(document.resolve(document.root()) instanceof Schema.Obj root)) {
            return document;
        }
        List<Schema.Field> extra = new ArrayList<>();
        if (inheritable) {
            extra.add(new Schema.Field(DataInheritance.PARENT, List.of(), new Schema.ListOf(new Schema.Ref(id), true), "Entries to inherit values from, in order"));
            extra.add(new Schema.Field(DataInheritance.ABSTRACT, List.of(), Schema.BOOL, "Only used as a parent, never loaded as an entry"));
        }
        reservedSchemas.forEach((key, field) -> extra.add(new Schema.Field(key, List.of(), field.describer().apply(context), field.doc())));
        DataNode defaults;
        try {
            defaults = write(defaultValue());
        } catch (RuntimeException e) {
            defaults = root.defaults();
        }
        Schema.Obj withDefaults = new Schema.Obj(root.name(), root.doc(), root.fields(), root.extra(), defaults);
        return context.finish(withDefaults).withFields(extra);
    }

    public T defaultValue() {
        if (defaultValue == null) {
            defaultValue = defaults.get();
        }
        return defaultValue;
    }

    private void checkBound() {
        if (spec == null) {
            throw new DataException("Data entry type " + id + " isn't registered");
        }
    }

    public DataEntry<T> parse(String entryId, DataNode node) {
        return parse(entryId, node, new ArrayList<>());
    }

    /**
     * Parses an entry. A field that can't be read keeps its default and adds a line to {@code problems}, and the entry
     * still loads. An entry that isn't an object fails with a {@link DataException}.
     */
    public DataEntry<T> parse(String entryId, DataNode node, List<String> problems) {
        checkBound();
        if (!node.isObject()) {
            throw new DataException(entryId + " must be an object");
        }
        DataNode values = node.copy();
        DataNode extras = DataNode.object();
        for (String key : reserved) {
            DataNode extra = values.remove(key);
            if (extra != null) {
                extras.put(key, extra);
            }
        }
        DataContext context = specs.context(Encoding.KEYED).with(DataContext.PROBLEMS, problems);
        T value = spec.update(TreeDataBuffer.reader(values), defaults.get(), context);
        return new DataEntry<>(entryId, value, extras);
    }

    public DataNode write(T value) {
        checkBound();
        TreeDataBuffer buffer = TreeDataBuffer.writer();
        spec.write(buffer, value, specs.context(Encoding.KEYED));
        return buffer.result();
    }

    /**
     * Replaces the entries with the parsed files. The result holds the entries that couldn't be read at all. Listeners
     * that throw are in it too, under {@code "<onReload>"}. Fields that couldn't be read are not failures and are in
     * {@link #problems()}.
     */
    public Map<String, Exception> load(Map<String, DataNode> files) {
        Map<String, DataEntry<T>> loaded = new TreeMap<>();
        Map<String, List<String>> soft = new TreeMap<>();
        Map<String, Exception> errors = new LinkedHashMap<>();
        Map<String, DataNode> nodes = files;
        if (inheritable) {
            DataInheritance.Result result = DataInheritance.resolve(files);
            errors.putAll(result.errors());
            nodes = result.nodes();
        }
        sources = Collections.unmodifiableMap(new TreeMap<>(files));
        resolved = Collections.unmodifiableMap(new TreeMap<>(nodes));
        for (Map.Entry<String, DataNode> file : nodes.entrySet()) {
            List<String> found = new ArrayList<>();
            DataNode node = file.getValue();
            if (inheritable) {
                if (DataInheritance.isAbstract(node)) {
                    continue;
                }
                node = node.copy();
                node.remove(DataInheritance.ABSTRACT);
            }
            try {
                loaded.put(file.getKey(), parse(file.getKey(), node, found));
                if (!found.isEmpty()) {
                    soft.put(file.getKey(), List.copyOf(found));
                }
            } catch (RuntimeException e) {
                errors.put(file.getKey(), e);
            }
        }
        entries = Collections.unmodifiableMap(new LinkedHashMap<>(loaded));
        problems = Collections.unmodifiableMap(new LinkedHashMap<>(soft));
        int failed = 0;
        for (Runnable listener : listeners) {
            try {
                listener.run();
            } catch (RuntimeException e) {
                failed++;
                errors.put(failed == 1 ? "<onReload>" : "<onReload#" + failed + ">", e);
            }
        }
        return errors;
    }

    /**
     * The fields that couldn't be read in the last {@link #load}, by entry id. Each line is a field path and a message.
     */
    public Map<String, List<String>> problems() {
        return problems;
    }

    /**
     * The files of the last {@link #load} as they were given, by entry id, abstract ones and ones that failed included.
     */
    public Map<String, DataNode> sources() {
        return sources;
    }

    /**
     * The files of the last {@link #load} after inheritance, by entry id. Equal to {@link #sources()} unless the type
     * {@link #isInheritable()}. Files whose parents couldn't be resolved are missing.
     */
    public Map<String, DataNode> resolved() {
        return resolved;
    }

    public T get(String entryId) {
        DataEntry<T> entry = entries.get(entryId);
        return entry == null ? null : entry.value();
    }

    public DataEntry<T> entry(String entryId) {
        return entries.get(entryId);
    }

    public Collection<DataEntry<T>> entries() {
        return entries.values();
    }

    public void onReload(Runnable listener) {
        listeners.add(listener);
    }

    @Override
    public String toString() {
        return id;
    }
}
