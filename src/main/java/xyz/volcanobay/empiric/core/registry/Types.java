package xyz.volcanobay.empiric.core.registry;

import java.lang.invoke.MethodType;
import java.lang.reflect.*;

final class Types {

    private Types() {
    }

    /**
     * The class a type erases to. Unlike {@code data.Types.raw}, a type variable erases to its first bound instead of
     * failing, since registry code only matches types and never builds a spec from them.
     */
    static Class<?> erasure(Type type) {
        if (type instanceof Class<?> cls) {
            return cls;
        }
        if (type instanceof ParameterizedType parameterized) {
            return (Class<?>) parameterized.getRawType();
        }
        if (type instanceof GenericArrayType array) {
            return Array.newInstance(erasure(array.getGenericComponentType()), 0).getClass();
        }
        if (type instanceof TypeVariable<?> variable) {
            return erasure(variable.getBounds()[0]);
        }
        if (type instanceof WildcardType wildcard) {
            return erasure(wildcard.getUpperBounds()[0]);
        }
        return Object.class;
    }

    static Type parameterized(Class<?> raw, Type... arguments) {
        return new Parameterized(raw, arguments);
    }

    private record Parameterized(Class<?> raw, Type[] arguments) implements ParameterizedType {

        @Override
        public Type[] getActualTypeArguments() {
            return arguments.clone();
        }

        @Override
        public Type getRawType() {
            return raw;
        }

        @Override
        public Type getOwnerType() {
            return null;
        }
    }

    static Type arg(Type type, int index) {
        if (type instanceof ParameterizedType parameterized && parameterized.getActualTypeArguments().length > index) {
            return parameterized.getActualTypeArguments()[index];
        }
        return null;
    }

    static boolean matches(Type produced, Type wanted) {
        if (wanted instanceof WildcardType || wanted instanceof TypeVariable<?>) {
            return true;
        }
        Class<?> wantedRaw = erasure(wanted);
        Class<?> producedRaw = erasure(produced);
        if (!wantedRaw.isAssignableFrom(producedRaw)) {
            return false;
        }
        if (wanted instanceof ParameterizedType wantedParameterized && produced instanceof ParameterizedType producedParameterized && wantedRaw == producedRaw) {
            Type[] wantedArgs = wantedParameterized.getActualTypeArguments();
            Type[] producedArgs = producedParameterized.getActualTypeArguments();
            for (int i = 0; i < wantedArgs.length; i++) {
                if (!argMatches(wantedArgs[i], producedArgs[i])) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean argMatches(Type wanted, Type actual) {
        if (wanted instanceof WildcardType || wanted instanceof TypeVariable<?> || actual instanceof TypeVariable<?>) {
            return true;
        }
        if (wanted instanceof ParameterizedType wantedParameterized) {
            if (!(actual instanceof ParameterizedType actualParameterized) || wantedParameterized.getRawType() != actualParameterized.getRawType()) {
                return false;
            }
            Type[] wantedArgs = wantedParameterized.getActualTypeArguments();
            Type[] actualArgs = actualParameterized.getActualTypeArguments();
            for (int i = 0; i < wantedArgs.length; i++) {
                if (!argMatches(wantedArgs[i], actualArgs[i])) {
                    return false;
                }
            }
            return true;
        }
        return wanted.equals(actual);
    }

    static boolean accepts(Class<?> parameter, Object value) {
        if (value == null) {
            return false;
        }
        Class<?> boxed = parameter.isPrimitive() ? MethodType.methodType(parameter).wrap().returnType() : parameter;
        return boxed.isInstance(value);
    }
}
