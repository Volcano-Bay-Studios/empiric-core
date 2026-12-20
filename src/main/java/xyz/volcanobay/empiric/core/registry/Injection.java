package xyz.volcanobay.empiric.core.registry;

import java.lang.reflect.*;
import java.util.*;
import java.util.function.Supplier;

final class Injection {

    record Target(RegistrationEntry entry, boolean lazy) {
    }

    private final RegistrySystem system;

    Injection(RegistrySystem system) {
        this.system = system;
    }

    Target resolve(RegistrationEntry requester, Type type, String named, String what) {
        Type wanted = type;
        boolean lazy = false;
        Class<?> raw = Types.erasure(type);
        if (raw == Ref.class || raw == Supplier.class) {
            Type arg = Types.arg(type, 0);
            if (arg == null) {
                throw new IllegalStateException(what + " needs a type argument to be injected");
            }
            lazy = true;
            wanted = arg;
        }
        String wantedId = named == null ? null : system.infer(named, requester.namespace(), what);
        List<RegistrationEntry> candidates = new ArrayList<>();
        for (RegistrationEntry candidate : system.injectable()) {
            if (wantedId != null && !wantedId.equals(candidate.id())) {
                continue;
            }
            if (candidate.produced != null && Types.matches(candidate.produced, wanted)) {
                candidates.add(candidate);
            }
        }
        if (candidates.size() != 1) {
            String found = candidates.isEmpty() ? "no entry" : "several entries (" + names(candidates) + ")";
            throw new IllegalStateException(what + " in " + requester.describe() + " can't be injected, " + found + " produce " + wanted.getTypeName() + (wantedId == null ? "" : " with the id " + wantedId));
        }
        return new Target(candidates.get(0), lazy);
    }

    private static String names(List<RegistrationEntry> entries) {
        StringBuilder names = new StringBuilder();
        for (RegistrationEntry entry : entries) {
            if (!names.isEmpty()) {
                names.append(", ");
            }
            names.append(entry.describe());
        }
        return names.toString();
    }

    private static String describe(Parameter parameter) {
        return "Parameter " + parameter.getName() + " (" + parameter.getParameterizedType().getTypeName() + ") of " + parameter.getDeclaringExecutable().toGenericString();
    }

    Object value(RegistrationEntry requester, Parameter parameter) {
        Named named = parameter.getAnnotation(Named.class);
        Target target = resolve(requester, parameter.getParameterizedType(), named == null ? null : named.value(), describe(parameter));
        if (target.lazy()) {
            return target.entry().ref;
        }
        if (!target.entry().ref.isBound()) {
            throw new IllegalStateException(requester.describe() + " needs " + target.entry().describe() + ", which isn't registered yet. Take it as Ref<T> or Supplier<T> if it registers later");
        }
        return target.entry().ref.get();
    }

    Object[] arguments(RegistrationEntry requester, Executable executable, Object[] leading, boolean hook, RegistrationContext context) {
        Parameter[] parameters = executable.getParameters();
        if (parameters.length < leading.length) {
            throw new IllegalStateException(executable.toGenericString() + " takes fewer parameters than the " + leading.length + " given to it");
        }
        Object[] arguments = new Object[parameters.length];
        for (int i = 0; i < parameters.length; i++) {
            Parameter parameter = parameters[i];
            if (i < leading.length) {
                if (!Types.accepts(parameter.getType(), leading[i])) {
                    throw new IllegalStateException(describe(parameter) + " doesn't accept " + leading[i]);
                }
                arguments[i] = leading[i];
            } else if (hook && parameter.getType() == String.class) {
                arguments[i] = requester.variant();
            } else if (context != null && parameter.getType() == RegistrationContext.class) {
                arguments[i] = context;
            } else {
                arguments[i] = value(requester, parameter);
            }
        }
        return arguments;
    }

    Constructor<?> pick(RegistrationEntry requester, Class<?> type, Object[] leading) {
        Constructor<?>[] constructors = type.getDeclaredConstructors();
        Arrays.sort(constructors, Comparator.comparingInt((Constructor<?> constructor) -> constructor.getParameterCount()).reversed());
        String failure = "it has no constructors";
        for (Constructor<?> constructor : constructors) {
            Parameter[] parameters = constructor.getParameters();
            if (parameters.length < leading.length) {
                continue;
            }
            boolean fits = true;
            for (int i = 0; i < parameters.length && fits; i++) {
                if (i < leading.length) {
                    fits = Types.accepts(parameters[i].getType(), leading[i]);
                    continue;
                }
                Named named = parameters[i].getAnnotation(Named.class);
                try {
                    resolve(requester, parameters[i].getParameterizedType(), named == null ? null : named.value(), describe(parameters[i]));
                } catch (IllegalStateException e) {
                    failure = e.getMessage();
                    fits = false;
                }
            }
            if (fits) {
                return constructor;
            }
        }
        throw new IllegalStateException("No constructor of " + type.getName() + " can be filled for " + requester.describe() + ", " + failure);
    }

    void collectEdges(RegistrationEntry requester, Executable executable, Set<RegistrationEntry> into, boolean tolerant) {
        for (Parameter parameter : executable.getParameters()) {
            if (tolerant && (parameter.getType() == String.class || parameter.getType() == RegistrationContext.class)) {
                continue;
            }
            Named named = parameter.getAnnotation(Named.class);
            Target target;
            try {
                target = resolve(requester, parameter.getParameterizedType(), named == null ? null : named.value(), describe(parameter));
            } catch (IllegalStateException e) {
                if (tolerant) {
                    continue;
                }
                throw e;
            }
            if (!target.lazy() && !(tolerant && target.entry() == requester)) {
                into.add(target.entry());
            }
        }
    }

    static Object invoke(Method method, Object[] arguments) {
        try {
            method.setAccessible(true);
            return method.invoke(null, arguments);
        } catch (InvocationTargetException e) {
            return rethrow(e.getCause(), method.toGenericString());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Couldn't call " + method.toGenericString(), e);
        }
    }

    static Object newInstance(Constructor<?> constructor, Object[] arguments) {
        try {
            constructor.setAccessible(true);
            return constructor.newInstance(arguments);
        } catch (InvocationTargetException e) {
            return rethrow(e.getCause(), constructor.toGenericString());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Couldn't call " + constructor.toGenericString(), e);
        }
    }

    private static Object rethrow(Throwable cause, String what) {
        if (cause instanceof RuntimeException runtime) {
            throw runtime;
        }
        if (cause instanceof Error error) {
            throw error;
        }
        throw new IllegalStateException(what + " threw an exception", cause);
    }
}
