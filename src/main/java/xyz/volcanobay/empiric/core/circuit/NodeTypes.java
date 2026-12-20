package xyz.volcanobay.empiric.core.circuit;

import xyz.volcanobay.empiric.core.data.layout.Accessors;
import xyz.volcanobay.empiric.core.registry.RegistrationAdapter;
import xyz.volcanobay.empiric.core.registry.RegistrationEntry;
import xyz.volcanobay.empiric.core.system.SystemScheduler;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Every node type made from {@link Node} methods, by id. Classes marked {@link Nodes} are read when they register;
 * {@link #read} does the same for a class by hand.
 */
public final class NodeTypes {

    public static final String REGISTRY = "empiric_core:node";

    private static final Map<String, NodeType> TYPES = new ConcurrentHashMap<>();
    private static final Map<String, String> CATEGORIES = new ConcurrentHashMap<>();
    private static final Map<String, Method> SOURCES = new ConcurrentHashMap<>();

    private NodeTypes() {
    }

    /**
     * Runs a change now when Java called the method, or through the run when a circuit did.
     */
    public static void later(NodeRun run, Runnable change) {
        if (run == null) {
            change.run();
        } else {
            run.later(change);
        }
    }

    public static NodeType get(String id) {
        return TYPES.get(id);
    }

    public static Collection<NodeType> all() {
        return List.copyOf(TYPES.values());
    }

    /**
     * The editor category a node type asked for, or an empty string.
     */
    public static String category(String id) {
        return CATEGORIES.getOrDefault(id, "");
    }

    /**
     * Reads the node methods of a class and registers them.
     */
    public static List<NodeType> read(Class<?> owner) {
        List<NodeType> types = new ArrayList<>();
        for (Method method : owner.getDeclaredMethods()) {
            Node annotation = method.getAnnotation(Node.class);
            if (annotation == null) {
                continue;
            }
            if (!Modifier.isStatic(method.getModifiers())) {
                throw new IllegalStateException("@Node method " + method + " has to be static");
            }
            Method earlier = SOURCES.putIfAbsent(annotation.value(), method);
            if (earlier != null && !earlier.equals(method)) {
                throw new IllegalStateException("The node type " + annotation.value() + " is declared by both " + earlier + " and " + method);
            }
            NodeType type = build(method, annotation);
            TYPES.put(type.id(), type);
            CATEGORIES.put(type.id(), annotation.category());
            types.add(type);
        }
        return types;
    }

    /**
     * Calls a bound node method with its arguments spread out.
     */
    public interface Invoker {
        Object invoke(Object[] args);
    }

    /**
     * Reads one record component.
     */
    public interface Getter {
        Object get(Object record);
    }

    private record Output(String port, Getter getter) {
    }

    private static NodeType build(Method method, Node annotation) {
        NodeType type = NodeType.of(annotation.value());
        Parameter[] parameters = method.getParameters();
        String[] names = new String[parameters.length];
        Class<?>[] classes = new Class<?>[parameters.length];
        if (!annotation.pure()) {
            type.input("in", CircuitKinds.PULSE);
        }
        for (int i = 0; i < parameters.length; i++) {
            Parameter parameter = parameters[i];
            classes[i] = parameter.getType();
            if (parameter.getType() == NodeRun.class) {
                continue;
            }
            if (!parameter.isNamePresent()) {
                throw new IllegalStateException("@Node " + method + " was compiled without -parameters, so its inputs have no names. Add -parameters to the compiler options");
            }
            names[i] = parameter.getName();
            type.input(names[i], kindOf(parameter.getType()));
        }
        Class<?> result = method.getReturnType();
        List<Output> outputs = new ArrayList<>();
        if (result.isRecord()) {
            for (RecordComponent component : result.getRecordComponents()) {
                type.output(component.getName(), kindOf(component.getType()));
                outputs.add(new Output(component.getName(), Accessors.bind(Getter.class, handle(component.getAccessor()))));
            }
        } else if (result != void.class) {
            type.output("out", kindOf(result));
            outputs.add(new Output("out", null));
        }
        boolean mayBeNone = !annotation.pure() && result != void.class && !result.isPrimitive();
        if (!annotation.pure()) {
            type.output("then", CircuitKinds.PULSE);
            if (mayBeNone) {
                type.output("none", CircuitKinds.PULSE);
            }
        }
        Invoker invoker = Accessors.bind(Invoker.class, handle(method).asSpreader(Object[].class, parameters.length));
        boolean pure = annotation.pure();
        boolean mainThread = annotation.mainThread();
        return type.evaluator(new NodeEvaluator() {
            @Override
            public void evaluate(NodeRun run) {
                if (!pure && (!run.isActive() || !run.pulsed("in"))) {
                    return;
                }
                Object[] args = new Object[names.length];
                for (int i = 0; i < names.length; i++) {
                    args[i] = names[i] == null ? run : argument(run, names[i], classes[i]);
                }
                Object value = invoker.invoke(args);
                if (value != null) {
                    for (Output output : outputs) {
                        run.output(output.port(), output.getter() == null ? value : output.getter().get(value));
                    }
                }
                if (!pure) {
                    run.pulse(mayBeNone && value == null ? "none" : "then");
                }
            }

            @Override
            public boolean mainThread() {
                return mainThread;
            }
        });
    }

    private static Object argument(NodeRun run, String port, Class<?> type) {
        if (type == boolean.class || type == Boolean.class) {
            return run.bool(port);
        }
        if (type == double.class || type == Double.class) {
            return run.number(port, 0);
        }
        if (type == float.class || type == Float.class) {
            return (float) run.number(port, 0);
        }
        if (type == int.class || type == Integer.class) {
            return (int) Math.round(run.number(port, 0));
        }
        if (type == long.class || type == Long.class) {
            return Math.round(run.number(port, 0));
        }
        if (type == String.class) {
            return run.text(port, "");
        }
        Object value = run.input(port);
        return type.isInstance(value) ? value : null;
    }

    private static String kindOf(Class<?> type) {
        CircuitKinds.Kind kind = CircuitKinds.of(type);
        return kind == null ? CircuitPort.ANY : kind.id();
    }

    private static MethodHandle handle(Method method) {
        try {
            MethodHandles.Lookup lookup;
            try {
                lookup = MethodHandles.privateLookupIn(method.getDeclaringClass(), MethodHandles.lookup());
            } catch (IllegalAccessException e) {
                method.setAccessible(true);
                lookup = MethodHandles.lookup();
            }
            return lookup.unreflect(method);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Can't call " + method, e);
        }
    }

    /**
     * Routes classes marked {@link Nodes} here.
     */
    public static final class Adapter implements RegistrationAdapter<Object> {

        @Override
        public String registry() {
            return REGISTRY;
        }

        @Override
        public Class<Object> valueType() {
            return Object.class;
        }

        @Override
        public List<Class<?>> sourceTypes() {
            return List.of(Object.class);
        }

        @Override
        public boolean routesByType() {
            return false;
        }

        @Override
        public String idOfClass(Class<?> cls) {
            return SystemScheduler.snakeCase(cls.getSimpleName());
        }

        @Override
        public Object create(RegistrationEntry entry) {
            return entry.sourceClass();
        }

        @Override
        public void register(RegistrationEntry entry, Supplier<Object> value) {
            read((Class<?>) value.get());
        }
    }
}
