package xyz.volcanobay.empiric.core.data.spec;

import xyz.volcanobay.empiric.core.data.*;
import xyz.volcanobay.empiric.core.data.layout.Accessors;
import xyz.volcanobay.empiric.core.data.layout.ComponentLayout;
import xyz.volcanobay.empiric.core.data.layout.KeyedFormat;
import xyz.volcanobay.empiric.core.data.schema.Schema;
import xyz.volcanobay.empiric.core.data.schema.SchemaContext;
import xyz.volcanobay.empiric.core.data.schema.Schemas;
import xyz.volcanobay.empiric.core.data.tree.DataNode;
import xyz.volcanobay.empiric.core.data.tree.TreeDataBuffer;
import xyz.volcanobay.empiric.core.data.value.DataObject;
import xyz.volcanobay.empiric.core.data.value.WeightedList;

import java.lang.invoke.MethodHandles;
import java.lang.reflect.*;
import java.util.*;
import java.util.function.Function;
import java.util.function.Supplier;

public final class TypeSpecs {

    public static final SpecFactory ENUMS = (type, raw, resolution, registry) -> raw.isEnum() ? new EnumSpec<>(raw) : null;

    public static final SpecFactory RECORDS = (type, raw, resolution, registry) -> {
        if (!raw.isRecord()) {
            return null;
        }
        List<ComponentLayout> components = registry.layout(raw).components();
        Slot<?>[] slots = new Slot<?>[components.size()];
        Resolution child = resolution.child(Mode.REPLACE);
        for (int i = 0; i < components.size(); i++) {
            Data data = components.get(i).data();
            Resolution componentResolution = data != null && data.names().length > 0 ? child.withNames(data.names()) : child;
            Slot<?> slot = registry.slot(components.get(i).genericType(), componentResolution);
            slots[i] = data != null && data.optional() ? NullableSpec.wrap(slot) : slot;
        }
        return new RecordSpec<>(raw, components, slots);
    };

    private TypeSpecs() {
    }

    /**
     * The defaults of a data entry type. For a record this is its {@code DEFAULT} constant if it declares one, and
     * otherwise an instance made of the default of each component. For a class it is a new instance each time.
     */
    @SuppressWarnings("unchecked")
    public static <T> Supplier<T> defaults(SpecRegistry registry, Class<T> type) {
        if (type.isRecord()) {
            RecordSpec<T> spec = (RecordSpec<T>) registry.spec(type);
            return spec::defaultInstance;
        }
        return () -> (T) registry.layout(type).newInstance();
    }

    private static Object emptyOf(Class<?> type) {
        if (type.isPrimitive()) {
            return Array.get(Array.newInstance(type, 1), 0);
        }
        if (type == Optional.class) {
            return Optional.empty();
        }
        if (type == OptionalInt.class) {
            return OptionalInt.empty();
        }
        if (type == OptionalDouble.class) {
            return OptionalDouble.empty();
        }
        if (type == OptionalLong.class) {
            return OptionalLong.empty();
        }
        if (type == List.class || type == Collection.class) {
            return List.of();
        }
        if (type == Set.class) {
            return Set.of();
        }
        if (type == Map.class) {
            return Map.of();
        }
        if (type == DataObject.class) {
            return DataObject.EMPTY;
        }
        if (type == WeightedList.class) {
            return WeightedList.empty();
        }
        return null;
    }

    static final class EnumSpec<E> implements Spec<E> {

        private final Class<?> type;
        private final E[] constants;
        private final Map<String, E> byName = new HashMap<>();
        private final Map<String, E> byNormalized = new HashMap<>();
        private final String valid;

        @SuppressWarnings("unchecked")
        EnumSpec(Class<?> type) {
            this.type = type;
            this.constants = (E[]) type.getEnumConstants();
            Method serialized = serializedNameMethod(type);
            List<String> names = new ArrayList<>();
            for (E constant : constants) {
                String name = ((Enum<?>) constant).name();
                byName.put(name, constant);
                names.add(name);
            }
            for (E constant : constants) {
                byNormalized.putIfAbsent(KeyedFormat.normalize(((Enum<?>) constant).name()), constant);
                String name = serialized == null ? null : serializedName(serialized, constant);
                if (name != null) {
                    byName.putIfAbsent(name, constant);
                    byNormalized.putIfAbsent(KeyedFormat.normalize(name), constant);
                    if (!names.contains(name)) {
                        names.add(name);
                    }
                }
            }
            this.valid = String.join(", ", names);
        }

        private static Method serializedNameMethod(Class<?> type) {
            try {
                Method method = type.getMethod("getSerializedName");
                if (method.getReturnType() != String.class || Modifier.isStatic(method.getModifiers())) {
                    return null;
                }
                method.setAccessible(true);
                return method;
            } catch (ReflectiveOperationException | RuntimeException e) {
                return null;
            }
        }

        private static String serializedName(Method method, Object constant) {
            try {
                return (String) method.invoke(constant);
            } catch (ReflectiveOperationException | RuntimeException e) {
                return null;
            }
        }

        private E lookup(String name) {
            E constant = byName.get(name);
            if (constant == null) {
                constant = byNormalized.get(KeyedFormat.normalize(name));
            }
            if (constant == null) {
                throw new DataException(type.getName() + " has no constant " + name + ", expected one of " + valid);
            }
            return constant;
        }

        @Override
        public void write(DataBuffer buffer, E value, DataContext context) {
            if (context.keyed()) {
                buffer.putString(((Enum<?>) value).name());
            } else {
                buffer.putVarInt(((Enum<?>) value).ordinal());
            }
        }

        @Override
        public E read(DataBuffer buffer, DataContext context) {
            if (context.keyed()) {
                return lookup(buffer.takeString());
            }
            int ordinal = buffer.takeVarInt();
            if (ordinal < 0 || ordinal >= constants.length) {
                throw new DataException(type.getName() + " has no constant at " + ordinal);
            }
            return constants[ordinal];
        }

        @Override
        public boolean keyed() {
            return true;
        }

        @Override
        public String toKey(E value) {
            return ((Enum<?>) value).name();
        }

        @Override
        public E fromKey(String key) {
            return lookup(key);
        }

        @Override
        public Schema describe(SchemaContext context) {
            List<String> names = new ArrayList<>();
            for (E constant : constants) {
                names.add(toKey(constant));
            }
            return new Schema.Choice(names);
        }
    }

    static final class RecordSpec<R> implements Spec<R> {

        private final Class<?> type;
        private final String[] ids;
        private final Slot<Object>[] slots;
        private final Accessors.ObjectGetter[] accessors;
        private final Function<Object[], Object> constructor;
        private final Object[] rawDefaults;
        private final Object[] emptyDefaults;
        private final Object declaredDefault;
        private final int primary;
        private final boolean arrayForm;
        private final Map<String, Integer> byId = new HashMap<>();
        private final List<List<String>> aliases = new ArrayList<>();
        private final String[] docs;
        private final Range[] ranges;

        @SuppressWarnings({"unchecked", "rawtypes"})
        RecordSpec(Class<?> type, List<ComponentLayout> components, Slot<?>[] slots) {
            this.type = type;
            this.ids = new String[components.size()];
            this.slots = (Slot<Object>[]) slots;
            this.accessors = new Accessors.ObjectGetter[components.size()];
            this.rawDefaults = new Object[components.size()];
            this.emptyDefaults = new Object[components.size()];
            this.docs = new String[components.size()];
            this.ranges = new Range[components.size()];
            Class<?>[] types = new Class<?>[components.size()];
            int primaryIndex = 0;
            try {
                MethodHandles.Lookup lookup = lookupIn(type);
                for (int i = 0; i < components.size(); i++) {
                    ComponentLayout component = components.get(i);
                    Data data = component.data();
                    ids[i] = component.id();
                    byId.put(ids[i], i);
                    aliases.add(data == null ? List.of() : List.of(data.aliases()));
                    Doc doc = component.annotation(Doc.class);
                    docs[i] = doc == null ? "" : doc.value();
                    ranges[i] = component.annotation(Range.class);
                    if (data != null) {
                        for (String alias : data.aliases()) {
                            byId.put(alias, i);
                        }
                        if (data.primary()) {
                            primaryIndex = i;
                        }
                    }
                    types[i] = component.type();
                    accessors[i] = component.getter();
                    rawDefaults[i] = types[i].isPrimitive() ? Array.get(Array.newInstance(types[i], 1), 0) : null;
                    emptyDefaults[i] = emptyOf(types[i]);
                }
                for (int i = 0; i < components.size(); i++) {
                    byId.putIfAbsent(KeyedFormat.normalize(ids[i]), i);
                    Data data = components.get(i).data();
                    if (data != null) {
                        for (String alias : data.aliases()) {
                            byId.putIfAbsent(KeyedFormat.normalize(alias), i);
                        }
                    }
                }
                Constructor<?> canonical = type.getDeclaredConstructor(types);
                canonical.setAccessible(true);
                this.constructor = Accessors.bind(Function.class, lookup.unreflectConstructor(canonical)
                        .asSpreader(Object[].class, components.size()));
                this.declaredDefault = declaredDefault(type);
            } catch (ReflectiveOperationException e) {
                throw new DataException("Can't access record " + type.getName(), e);
            }
            this.primary = primaryIndex;
            Class<?> first = components.size() == 0 ? null : types[0];
            this.arrayForm = components.size() >= 2 && !Collection.class.isAssignableFrom(first) && !first.isArray() && !Map.class.isAssignableFrom(first);
        }

        private static Object declaredDefault(Class<?> type) throws ReflectiveOperationException {
            Field field;
            try {
                field = type.getDeclaredField("DEFAULT");
            } catch (NoSuchFieldException e) {
                return null;
            }
            if (!Modifier.isStatic(field.getModifiers()) || !type.isAssignableFrom(field.getType())) {
                return null;
            }
            field.setAccessible(true);
            return field.get(null);
        }

        private static MethodHandles.Lookup lookupIn(Class<?> type) {
            try {
                return MethodHandles.privateLookupIn(type, MethodHandles.lookup());
            } catch (IllegalAccessException e) {
                return MethodHandles.lookup();
            }
        }

        private Object component(R value, int index) {
            return accessors[index].get(value);
        }

        @SuppressWarnings("unchecked")
        private R construct(Object[] values) {
            return (R) constructor.apply(values);
        }

        @Override
        public Schema describe(SchemaContext context) {
            List<Schema.Field> fields = new ArrayList<>();
            for (int i = 0; i < ids.length; i++) {
                Schema schema = Schemas.ranged(context.describe(slots[i].spec()), ranges[i]);
                fields.add(new Schema.Field(ids[i], aliases.get(i), schema, docs[i]));
            }
            Doc doc = type.getAnnotation(Doc.class);
            DataNode defaults;
            try {
                defaults = context.write(this, defaultInstance());
            } catch (RuntimeException e) {
                defaults = null;
            }
            return new Schema.Obj(type.getSimpleName(), doc == null ? "" : doc.value(), fields, null, defaults);
        }

        @SuppressWarnings("unchecked")
        R defaultInstance() {
            return declaredDefault != null ? (R) declaredDefault : construct(emptyDefaults.clone());
        }

        @SuppressWarnings("unchecked")
        private Object[] baseValues(R existing) {
            Object source = existing != null ? existing : declaredDefault;
            if (source == null) {
                return emptyDefaults.clone();
            }
            Object[] values = new Object[slots.length];
            for (int i = 0; i < values.length; i++) {
                values[i] = component((R) source, i);
            }
            return values;
        }

        @Override
        public void write(DataBuffer buffer, R value, DataContext context) {
            if (context.keyed()) {
                buffer.beginObject(ids.length);
                for (int i = 0; i < ids.length; i++) {
                    int marker = buffer.beginEntry(ids[i]);
                    slots[i].write(buffer, component(value, i), context);
                    buffer.endEntry(marker);
                }
                buffer.endObject();
                return;
            }
            for (int i = 0; i < slots.length; i++) {
                slots[i].write(buffer, component(value, i), context);
            }
        }

        @Override
        public R read(DataBuffer buffer, DataContext context) {
            if (context.keyed() && buffer.structured()) {
                return readNode(buffer.takeNode(), null, context);
            }
            Object[] values = rawDefaults.clone();
            if (context.keyed()) {
                int count = buffer.takeObject();
                for (int i = 0; i < count; i++) {
                    DataBuffer.Entry entry = buffer.takeEntry();
                    Integer index = byId.get(entry.key());
                    if (index == null) {
                        buffer.skipEntry(entry);
                        continue;
                    }
                    values[index] = slots[index].read(buffer, null, context);
                    buffer.finishEntry(entry);
                }
                buffer.endObject();
                return construct(values);
            }
            for (int i = 0; i < slots.length; i++) {
                values[i] = slots[i].read(buffer, null, context);
            }
            return construct(values);
        }

        @Override
        public R update(DataBuffer buffer, R existing, DataContext context) {
            if (context.keyed() && buffer.structured()) {
                return readNode(buffer.takeNode(), existing, context);
            }
            return read(buffer, context);
        }

        private R readNode(DataNode node, R existing, DataContext context) {
            Object[] values = baseValues(existing);
            List<String> problems = context.get(DataContext.PROBLEMS);
            if (node.isObject()) {
                for (Map.Entry<String, DataNode> entry : node.entries().entrySet()) {
                    Integer index = KeyedFormat.find(byId, entry.getKey());
                    if (index != null && !entry.getKey().equals(TreeDataBuffer.VERSION_KEY)) {
                        readComponent(values, index, entry.getValue(), entry.getKey(), problems, context);
                    }
                }
            } else if (node.isArray() && arrayForm) {
                List<DataNode> elements = node.elements();
                for (int i = 0; i < elements.size() && i < slots.length; i++) {
                    readComponent(values, i, elements.get(i), ids[i], problems, context);
                }
                if (elements.size() > slots.length) {
                    DataException tooMany = new DataException(type.getSimpleName() + " takes " + slots.length + " values but got " + elements.size());
                    if (problems == null) {
                        throw tooMany;
                    }
                    KeyedFormat.report(problems, KeyedFormat.path(context, type.getSimpleName()), tooMany);
                }
            } else if (!node.isNull() && slots.length > 0) {
                readComponent(values, primary, node, ids[primary], problems, context);
            }
            return construct(values);
        }

        private void readComponent(Object[] values, int index, DataNode node, String key, List<String> problems, DataContext context) {
            if (problems == null) {
                values[index] = slots[index].read(TreeDataBuffer.reader(node), null, context);
                return;
            }
            String path = KeyedFormat.path(context, key);
            try {
                values[index] = slots[index].read(TreeDataBuffer.reader(node), null, context.with(DataContext.PATH, path));
            } catch (RuntimeException e) {
                KeyedFormat.report(problems, path, e);
            }
        }

        @Override
        public Object capture(R value) {
            Object[] image = new Object[slots.length];
            for (int i = 0; i < slots.length; i++) {
                Object component = component(value, i);
                image[i] = component == null ? null : slots[i].spec().capture(component);
            }
            return image;
        }

        @Override
        public boolean matches(R value, Object captured) {
            Object[] image = (Object[]) captured;
            for (int i = 0; i < slots.length; i++) {
                Object component = component(value, i);
                if (component == null || image[i] == null ? component != image[i] : !slots[i].spec().matches(component, image[i])) {
                    return false;
                }
            }
            return true;
        }

        @Override
        public boolean same(R first, R second) {
            for (int i = 0; i < slots.length; i++) {
                Object a = component(first, i);
                Object b = component(second, i);
                if (a == null || b == null ? a != b : !slots[i].spec().same(a, b)) {
                    return false;
                }
            }
            return true;
        }

        @Override
        public void print(R value, DataPrinter printer) {
            printer.open(type.getSimpleName() + " {");
            for (int i = 0; i < slots.length; i++) {
                printer.entry(ids[i], component(value, i), slots[i].spec());
            }
            printer.close("}");
        }
    }
}
