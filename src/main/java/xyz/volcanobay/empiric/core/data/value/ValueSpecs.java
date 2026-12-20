package xyz.volcanobay.empiric.core.data.value;

import xyz.volcanobay.empiric.core.data.*;
import xyz.volcanobay.empiric.core.data.layout.KeyedFormat;
import xyz.volcanobay.empiric.core.data.schema.Schema;
import xyz.volcanobay.empiric.core.data.schema.SchemaContext;
import xyz.volcanobay.empiric.core.data.tree.DataNode;
import xyz.volcanobay.empiric.core.data.tree.TreeDataBuffer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

public final class ValueSpecs {

    public static final Spec<IntRange> INT_RANGE = new NodeSpec<IntRange>(IntRange::parse, IntRange::toNode, (buffer, value) -> {
        buffer.putInt(value.min());
        buffer.putInt(value.max());
    }, buffer -> new IntRange(buffer.takeInt(), buffer.takeInt()), new Schema.Obj("IntRange", List.of(new Schema.Field("min", Schema.INT), new Schema.Field("max", Schema.INT))));
    public static final Spec<DoubleRange> DOUBLE_RANGE = new NodeSpec<DoubleRange>(DoubleRange::parse, DoubleRange::toNode, (buffer, value) -> {
        buffer.putDouble(value.min());
        buffer.putDouble(value.max());
    }, buffer -> new DoubleRange(buffer.takeDouble(), buffer.takeDouble()), new Schema.Obj("DoubleRange", List.of(new Schema.Field("min", Schema.DECIMAL), new Schema.Field("max", Schema.DECIMAL))));
    public static final Spec<Chance> CHANCE = new NodeSpec<Chance>(Chance::parse, chance -> DataNode.of(chance.value()), (buffer, value) -> buffer.putDouble(value.value()), buffer -> new Chance(buffer.takeDouble()), Schema.DECIMAL.range(0, 1));
    public static final Spec<Color> COLOR = new NodeSpec<Color>(Color::parse, Color::toNode, (buffer, value) -> buffer.putInt(value.argb()), buffer -> new Color(buffer.takeInt()), new Schema.Text("color"));
    public static final Spec<Ticks> TICKS = new NodeSpec<Ticks>(Ticks::parse, ticks -> DataNode.of(ticks.ticks()), (buffer, value) -> buffer.putLong(value.ticks()), buffer -> new Ticks(buffer.takeLong()), Schema.INT.range(0, Long.MAX_VALUE));
    public static final Spec<DataObject> DATA_OBJECT = new DataObjectSpec();

    public static final SpecFactory WEIGHTED_LISTS = (type, raw, resolution, registry) -> {
        if (raw != WeightedList.class) {
            return null;
        }
        return new WeightedListSpec<>(registry.slot(Types.argument(type, 0), resolution.child(Mode.REPLACE)));
    };

    public static final SpecFactory TUPLES = (type, raw, resolution, registry) -> {
        if (raw == Pair.class) {
            Slot<?>[] slots = {registry.slot(Types.argument(type, 0), resolution.child(Mode.REPLACE)), registry.slot(Types.argument(type, 1), resolution.child(Mode.REPLACE))};
            return new TupleSpec<Pair<Object, Object>>("Pair", objectSlots(slots), resolution.names(), List.of("first", "second"),
                    values -> new Pair<>(values[0], values[1]), pair -> new Object[]{pair.first(), pair.second()});
        }
        if (raw == Triple.class) {
            Slot<?>[] slots = {registry.slot(Types.argument(type, 0), resolution.child(Mode.REPLACE)), registry.slot(Types.argument(type, 1), resolution.child(Mode.REPLACE)),
                    registry.slot(Types.argument(type, 2), resolution.child(Mode.REPLACE))};
            return new TupleSpec<Triple<Object, Object, Object>>("Triple", objectSlots(slots), resolution.names(), List.of("first", "second", "third"),
                    values -> new Triple<>(values[0], values[1], values[2]), triple -> new Object[]{triple.first(), triple.second(), triple.third()});
        }
        return null;
    };

    private ValueSpecs() {
    }

    public static void register(SpecRegistry registry) {
        registry.register(IntRange.class, INT_RANGE);
        registry.register(DoubleRange.class, DOUBLE_RANGE);
        registry.register(Chance.class, CHANCE);
        registry.register(Color.class, COLOR);
        registry.register(Ticks.class, TICKS);
        registry.register(DataObject.class, DATA_OBJECT);
        registry.register(WEIGHTED_LISTS);
        registry.register(TUPLES);
    }

    private interface Writer<T> {
        void write(DataBuffer buffer, T value);
    }

    private interface Reader<T> {
        T read(DataBuffer buffer);
    }

    private record NodeSpec<T>(Function<DataNode, T> parser, Function<T, DataNode> formatter, Writer<T> writer,
                               Reader<T> reader, Schema schema) implements Spec<T> {

        @Override
        public Schema describe(SchemaContext context) {
            return schema;
        }

        @Override
        public void write(DataBuffer buffer, T value, DataContext context) {
            if (buffer.structured()) {
                buffer.putNode(formatter.apply(value));
                return;
            }
            writer.write(buffer, value);
        }

        @Override
        public T read(DataBuffer buffer, DataContext context) {
            if (buffer.structured()) {
                return parser.apply(buffer.takeNode());
            }
            return reader.read(buffer);
        }
    }

    private static final class DataObjectSpec implements Spec<DataObject> {

        @Override
        public Schema describe(SchemaContext context) {
            return new Schema.Raw("json");
        }

        private static final int NULL = 0;
        private static final int STRING = 1;
        private static final int INTEGER = 2;
        private static final int DECIMAL = 3;
        private static final int BOOLEAN = 4;
        private static final int ARRAY = 5;
        private static final int OBJECT = 6;

        @Override
        public void write(DataBuffer buffer, DataObject value, DataContext context) {
            if (buffer.structured()) {
                buffer.putNode(value.node());
                return;
            }
            writeNode(buffer, value.node());
        }

        @Override
        public DataObject read(DataBuffer buffer, DataContext context) {
            DataNode node = buffer.structured() ? buffer.takeNode() : readNode(buffer);
            if (node.isNull()) {
                return DataObject.EMPTY;
            }
            if (!node.isObject()) {
                throw new DataException("Expected an object but found " + node);
            }
            return new DataObject(buffer.structured() ? node.copy() : node, context.registry());
        }

        private static void writeNode(DataBuffer buffer, DataNode node) {
            switch (node.kind()) {
                case NULL -> buffer.putByte(NULL);
                case STRING -> {
                    buffer.putByte(STRING);
                    buffer.putString(node.asString());
                }
                case NUMBER -> {
                    if (Values.isInteger(node)) {
                        buffer.putByte(INTEGER);
                        buffer.putSignedVarLong(node.asNumber().longValue());
                    } else {
                        buffer.putByte(DECIMAL);
                        buffer.putDouble(node.asNumber().doubleValue());
                    }
                }
                case BOOLEAN -> {
                    buffer.putByte(BOOLEAN);
                    buffer.putBoolean(node.asBoolean());
                }
                case ARRAY -> {
                    buffer.putByte(ARRAY);
                    buffer.putVarInt(node.elements().size());
                    for (DataNode element : node.elements()) {
                        writeNode(buffer, element);
                    }
                }
                case OBJECT -> {
                    buffer.putByte(OBJECT);
                    buffer.putVarInt(node.entries().size());
                    for (Map.Entry<String, DataNode> entry : node.entries().entrySet()) {
                        buffer.putString(entry.getKey());
                        writeNode(buffer, entry.getValue());
                    }
                }
            }
        }

        private static DataNode readNode(DataBuffer buffer) {
            int kind = buffer.takeByte();
            switch (kind) {
                case NULL -> {
                    return DataNode.NULL;
                }
                case STRING -> {
                    return DataNode.of(buffer.takeString());
                }
                case INTEGER -> {
                    return DataNode.of(buffer.takeSignedVarLong());
                }
                case DECIMAL -> {
                    return DataNode.of(buffer.takeDouble());
                }
                case BOOLEAN -> {
                    return DataNode.of(buffer.takeBoolean());
                }
                case ARRAY -> {
                    DataNode array = DataNode.array();
                    int size = buffer.takeVarInt();
                    for (int i = 0; i < size; i++) {
                        array.add(readNode(buffer));
                    }
                    return array;
                }
                case OBJECT -> {
                    DataNode object = DataNode.object();
                    int size = buffer.takeVarInt();
                    for (int i = 0; i < size; i++) {
                        object.put(buffer.takeString(), readNode(buffer));
                    }
                    return object;
                }
                default -> throw new DataException("Unknown data node kind " + kind);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static Slot<Object>[] objectSlots(Slot<?>[] slots) {
        return (Slot<Object>[]) slots;
    }

    private record WeightedListSpec<T>(Slot<T> element) implements Spec<WeightedList<T>> {

            @Override
            public void write(DataBuffer buffer, WeightedList<T> value, DataContext context) {
                if (!buffer.structured()) {
                    buffer.putVarInt(value.size());
                    for (WeightedList.Entry<T> entry : value.entries()) {
                        buffer.putDouble(entry.weight());
                        element.write(buffer, entry.value(), context);
                    }
                    return;
                }
                DataNode array = DataNode.array();
                for (WeightedList.Entry<T> entry : value.entries()) {
                    TreeDataBuffer writer = TreeDataBuffer.writer();
                    element.write(writer, entry.value(), context);
                    DataNode written = writer.result();
                    boolean ambiguous = written.isObject() && (written.entries().containsKey("value") || written.entries().containsKey("weight"));
                    if (entry.weight() == 1 && !ambiguous) {
                        array.add(written);
                        continue;
                    }
                    DataNode wrapped = DataNode.object();
                    wrapped.put("weight", DataNode.of(entry.weight()));
                    wrapped.put("value", written);
                    array.add(wrapped);
                }
                buffer.putNode(array);
            }

            @Override
            public WeightedList<T> read(DataBuffer buffer, DataContext context) {
                WeightedList.Builder<T> builder = WeightedList.builder();
                if (!buffer.structured()) {
                    int count = buffer.takeVarInt();
                    for (int i = 0; i < count; i++) {
                        double weight = buffer.takeDouble();
                        builder.add(element.read(buffer, null, context), weight);
                    }
                    return builder.build();
                }
                DataNode node = buffer.takeNode();
                if (node.isNull()) {
                    return WeightedList.empty();
                }
                if (node.isObject() && element.spec().keyed() && !node.entries().containsKey("value")) {
                    for (Map.Entry<String, DataNode> entry : node.entries().entrySet()) {
                        builder.add(element.spec().fromKey(entry.getKey()), entry.getValue().asNumber().doubleValue());
                    }
                    return builder.build();
                }
                for (DataNode each : node.elementsOrSelf()) {
                    readEntry(builder, each, context);
                }
                return builder.build();
            }

            @Override
            public Schema describe(SchemaContext context) {
                Schema entry = new Schema.Obj("Weighted", List.of(new Schema.Field("weight", Schema.DECIMAL.range(0, Double.POSITIVE_INFINITY)), new Schema.Field("value", context.describe(element.spec()))));
                return new Schema.ListOf(entry, false);
            }

            private void readEntry(WeightedList.Builder<T> builder, DataNode node, DataContext context) {
                if (node.isObject()) {
                    DataNode value = node.get("value");
                    if (value != null) {
                        builder.add(parse(value, context), weightOf(node.get("weight")));
                        return;
                    }
                    if (node.get("weight") != null) {
                        DataNode copy = node.copy();
                        DataNode weight = copy.remove("weight");
                        builder.add(parse(copy, context), weightOf(weight));
                        return;
                    }
                }
                builder.add(parse(node, context));
            }

            private T parse(DataNode node, DataContext context) {
                return element.read(TreeDataBuffer.reader(node), null, context);
            }

            private static double weightOf(DataNode node) {
                return node == null ? 1 : node.asNumber().doubleValue();
            }
        }

    private record TupleSpec<R>(String name, Slot<Object>[] slots, List<String> names, List<String> defaultKeys,
                                Function<Object[], R> maker, Function<R, Object[]> splitter) implements Spec<R> {

            TupleSpec {
                if (!names.isEmpty() && names.size() != slots.length) {
                    throw new DataException(name + " has " + slots.length + " parts but @Data(names) lists " + names.size());
                }
            }

            @Override
            public Schema describe(SchemaContext context) {
                List<Schema> parts = new ArrayList<>();
                for (Slot<Object> slot : slots) {
                    parts.add(context.describe(slot.spec()));
                }
                if (names.isEmpty()) {
                    return new Schema.Tuple(parts);
                }
                List<Schema.Field> fields = new ArrayList<>();
                for (int i = 0; i < parts.size(); i++) {
                    fields.add(new Schema.Field(names.get(i), parts.get(i)));
                }
                return new Schema.Obj(name, fields);
            }

            @Override
            public void write(DataBuffer buffer, R value, DataContext context) {
                Object[] parts = splitter.apply(value);
                if (!buffer.structured()) {
                    for (int i = 0; i < slots.length; i++) {
                        slots[i].write(buffer, parts[i], context);
                    }
                    return;
                }
                if (names.isEmpty()) {
                    buffer.beginArray(slots.length);
                    for (int i = 0; i < slots.length; i++) {
                        buffer.element();
                        slots[i].write(buffer, parts[i], context);
                    }
                    buffer.endArray();
                    return;
                }
                buffer.beginObject(slots.length);
                for (int i = 0; i < slots.length; i++) {
                    int marker = buffer.beginEntry(names.get(i));
                    slots[i].write(buffer, parts[i], context);
                    buffer.endEntry(marker);
                }
                buffer.endObject();
            }

            @Override
            public R read(DataBuffer buffer, DataContext context) {
                Object[] parts = new Object[slots.length];
                if (!buffer.structured()) {
                    for (int i = 0; i < slots.length; i++) {
                        parts[i] = slots[i].read(buffer, null, context);
                    }
                    return maker.apply(parts);
                }
                DataNode node = buffer.takeNode();
                List<DataNode> nodes = nodesOf(node);
                for (int i = 0; i < slots.length; i++) {
                    parts[i] = slots[i].read(TreeDataBuffer.reader(nodes.get(i)), null, context);
                }
                return maker.apply(parts);
            }

            private List<DataNode> nodesOf(DataNode node) {
                if (node.isArray()) {
                    if (node.elements().size() != slots.length) {
                        throw new DataException(name + " needs " + slots.length + " values but found " + node);
                    }
                    return node.elements();
                }
                if (!node.isObject()) {
                    throw new DataException("Expected an array or object for " + name + " but found " + node);
                }
                Map<String, DataNode> index = KeyedFormat.indexKeys(node.entries());
                List<DataNode> found = lookup(index, names);
                if (found == null) {
                    found = lookup(index, defaultKeys);
                }
                if (found != null) {
                    return found;
                }
                if (node.entries().size() != slots.length) {
                    throw new DataException(name + " needs the keys " + (names.isEmpty() ? defaultKeys : names) + " but found " + node);
                }
                return List.copyOf(node.entries().values());
            }

            private List<DataNode> lookup(Map<String, DataNode> index, List<String> keys) {
                if (keys.isEmpty()) {
                    return null;
                }
                DataNode[] found = new DataNode[keys.size()];
                for (int i = 0; i < found.length; i++) {
                    found[i] = KeyedFormat.find(index, keys.get(i));
                    if (found[i] == null) {
                        return null;
                    }
                }
                return List.of(found);
            }
        }
}
