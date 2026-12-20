package xyz.volcanobay.empiric.core.data.spec;

import xyz.volcanobay.empiric.core.data.DataBuffer;
import xyz.volcanobay.empiric.core.data.Spec;
import xyz.volcanobay.empiric.core.data.SpecRegistry;
import xyz.volcanobay.empiric.core.data.schema.Schema;

public final class PrimitiveSpecs {

    public static final Spec<Boolean> BOOLEAN = SimpleSpec.of(DataBuffer::putBoolean, DataBuffer::takeBoolean).describedAs(Schema.BOOL);
    public static final Spec<Byte> BYTE = SimpleSpec.of((buffer, value) -> buffer.putByte(value), DataBuffer::takeByte).describedAs(Schema.INT.range(Byte.MIN_VALUE, Byte.MAX_VALUE));
    public static final Spec<Short> SHORT = SimpleSpec.of((buffer, value) -> buffer.putShort(value), DataBuffer::takeShort).describedAs(Schema.INT.range(Short.MIN_VALUE, Short.MAX_VALUE));
    public static final Spec<Character> CHAR = SimpleSpec.of(DataBuffer::putChar, DataBuffer::takeChar).describedAs(new Schema.Text("char"));
    public static final Spec<Integer> INT = SimpleSpec.keyed(DataBuffer::putSignedVarInt, DataBuffer::takeSignedVarInt, String::valueOf, Integer::parseInt).describedAs(Schema.INT.range(Integer.MIN_VALUE, Integer.MAX_VALUE));
    public static final Spec<Long> LONG = SimpleSpec.keyed(DataBuffer::putSignedVarLong, DataBuffer::takeSignedVarLong, String::valueOf, Long::parseLong).describedAs(Schema.INT);
    public static final Spec<Float> FLOAT = SimpleSpec.of(DataBuffer::putFloat, DataBuffer::takeFloat).describedAs(Schema.DECIMAL);
    public static final Spec<Double> DOUBLE = SimpleSpec.of(DataBuffer::putDouble, DataBuffer::takeDouble).describedAs(Schema.DECIMAL);

    private PrimitiveSpecs() {
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void register(SpecRegistry registry) {
        registry.register(Boolean.class, BOOLEAN);
        registry.register(boolean.class, BOOLEAN);
        registry.register(Byte.class, BYTE);
        registry.register(byte.class, BYTE);
        registry.register(Short.class, SHORT);
        registry.register(short.class, SHORT);
        registry.register(Character.class, CHAR);
        registry.register(char.class, CHAR);
        registry.register(Integer.class, INT);
        registry.register(int.class, INT);
        registry.register(Long.class, LONG);
        registry.register(long.class, LONG);
        registry.register(Float.class, FLOAT);
        registry.register(float.class, FLOAT);
        registry.register(Double.class, DOUBLE);
        registry.register(double.class, DOUBLE);
    }
}
