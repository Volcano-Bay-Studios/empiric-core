package xyz.volcanobay.empiric.core.module;

import xyz.volcanobay.empiric.core.data.layout.Accessors;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Finds {@link Subscribe} methods on a module class when its type registers. Reflection is only used here.
 */
final class ModuleSubscriptions {

    static final String OWNER = "self";

    private ModuleSubscriptions() {
    }

    static void register(ModuleType<?, ?> type) {
        Set<String> seen = new HashSet<>();
        for (Class<?> current = type.moduleClass(); current != null && current != Module.class; current = current.getSuperclass()) {
            for (Method method : current.getDeclaredMethods()) {
                Subscribe subscribe = method.getAnnotation(Subscribe.class);
                if (subscribe == null || method.isBridge()) {
                    continue;
                }
                String name = current.getName() + "#" + method.getName();
                if (Modifier.isStatic(method.getModifiers())) {
                    throw new IllegalStateException("@Subscribe method " + name + " can't be static");
                }
                if (method.getParameterCount() != 1 || method.getParameterTypes()[0].isPrimitive()) {
                    throw new IllegalStateException("@Subscribe method " + name + " has to take exactly one payload object");
                }
                Class<?> payload = method.getParameterTypes()[0];
                if (!seen.add(method.getName() + "(" + payload.getName() + ")")) {
                    continue;
                }
                EventOrder order = new EventOrder(Set.of(subscribe.before()), Set.of(subscribe.after()));
                type.events.add(OWNER, ModuleEvent.of(payload), bind(method, name), order);
            }
        }
    }

    private static ModuleEventListener<?, ?> bind(Method method, String name) {
        MethodHandles.Lookup lookup;
        try {
            lookup = MethodHandles.privateLookupIn(method.getDeclaringClass(), MethodHandles.lookup());
        } catch (IllegalAccessException e) {
            method.setAccessible(true);
            lookup = MethodHandles.lookup();
        }
        try {
            MethodHandle handle = lookup.unreflect(method);
            if (handle.type().returnType() != void.class) {
                handle = MethodHandles.dropReturn(handle);
            }
            handle = handle.asType(MethodType.methodType(void.class, Object.class, Object.class));
            return Accessors.bind(ModuleEventListener.class, handle);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Can't call @Subscribe method " + name, e);
        }
    }

    /**
     * Orders the listeners of every type for one event. A listener runs before the types in its {@code before} and after
     * those in its {@code after}, otherwise in type registration order.
     *
     * @throws IllegalStateException when the orders form a cycle
     */
    static Route route(List<ModuleType<?, ?>> types, ModuleEvent<?> event) {
        List<ModuleType<?, ?>> nodeTypes = new ArrayList<>();
        List<ModuleEventBus.Entry> nodeEntries = new ArrayList<>();
        for (ModuleType<?, ?> type : types) {
            for (ModuleEventBus.Entry entry : type.events.entries(event)) {
                nodeTypes.add(type);
                nodeEntries.add(entry);
            }
        }
        int count = nodeTypes.size();
        if (count == 0) {
            return Route.EMPTY;
        }
        List<List<Integer>> next = new ArrayList<>();
        int[] incoming = new int[count];
        for (int i = 0; i < count; i++) {
            next.add(new ArrayList<>());
        }
        for (int i = 0; i < count; i++) {
            EventOrder order = nodeEntries.get(i).order();
            for (int j = 0; j < count; j++) {
                if (i == j) {
                    continue;
                }
                String other = nodeTypes.get(j).id();
                if (order.before().contains(other)) {
                    next.get(i).add(j);
                    incoming[j]++;
                }
                if (order.after().contains(other)) {
                    next.get(j).add(i);
                    incoming[i]++;
                }
            }
        }
        ModuleType<?, ?>[] routeTypes = new ModuleType<?, ?>[count];
        ModuleEventListener<?, ?>[] listeners = new ModuleEventListener<?, ?>[count];
        String[] owners = new String[count];
        boolean[] done = new boolean[count];
        for (int placed = 0; placed < count; placed++) {
            int pick = -1;
            for (int i = 0; i < count; i++) {
                if (!done[i] && incoming[i] == 0) {
                    pick = i;
                    break;
                }
            }
            if (pick < 0) {
                List<String> stuck = new ArrayList<>();
                for (int i = 0; i < count; i++) {
                    if (!done[i]) {
                        stuck.add(nodeTypes.get(i).id());
                    }
                }
                throw new IllegalStateException("Listeners of " + event + " have a before/after cycle among " + stuck);
            }
            done[pick] = true;
            for (int target : next.get(pick)) {
                incoming[target]--;
            }
            routeTypes[placed] = nodeTypes.get(pick);
            listeners[placed] = nodeEntries.get(pick).listener();
            owners[placed] = nodeEntries.get(pick).owner();
        }
        return new Route(routeTypes, listeners, owners);
    }

    record Route(ModuleType<?, ?>[] types, ModuleEventListener<?, ?>[] listeners, String[] owners) {

        static final Route EMPTY = new Route(new ModuleType<?, ?>[0], new ModuleEventListener<?, ?>[0], new String[0]);
    }
}
