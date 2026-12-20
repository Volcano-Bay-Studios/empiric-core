package xyz.volcanobay.empiric.core.registry;

import xyz.volcanobay.empiric.core.module.Behavior;
import xyz.volcanobay.empiric.core.module.BehaviorKey;
import xyz.volcanobay.empiric.core.module.ModuleSystem;

import java.lang.reflect.Type;
import java.util.List;
import java.util.function.Supplier;

/**
 * Registers {@link Behavior} interfaces. A class entry fills the {@code Ref<BehaviorKey<Self>>} fields of the class, and
 * a {@code Ref<BehaviorKey<X>>} field with {@code @Register} registers X. Entries are registered in the behaviors phase.
 */
@SuppressWarnings({"rawtypes", "unchecked"})
public final class BehaviorAdapter implements RegistrationAdapter<BehaviorKey> {

    public static final String REGISTRY = "empiric-core:behavior";

    private final ModuleSystem modules;

    public BehaviorAdapter(ModuleSystem modules) {
        this.modules = modules;
    }

    @Override
    public String registry() {
        return REGISTRY;
    }

    @Override
    public Class<BehaviorKey> valueType() {
        return BehaviorKey.class;
    }

    @Override
    public List<Class<?>> sourceTypes() {
        return List.of(Behavior.class);
    }

    @Override
    public String idOfClass(Class<?> cls) {
        return xyz.volcanobay.empiric.core.system.SystemScheduler.snakeCase(cls.getSimpleName());
    }

    @Override
    public Type producedType(RegistrationEntry entry) {
        if (entry.source() == RegistrationEntry.Kind.CLASS) {
            return Types.parameterized(BehaviorKey.class, entry.sourceClass());
        }
        return entry.targetType();
    }

    @Override
    public BehaviorKey create(RegistrationEntry entry) {
        Class<?> behavior;
        if (entry.source() == RegistrationEntry.Kind.CLASS) {
            behavior = entry.sourceClass();
        } else if (entry.source() == RegistrationEntry.Kind.REF_FIELD) {
            Type argument = Types.arg(entry.targetType(), 0);
            if (argument == null) {
                throw new IllegalStateException(entry.describe() + " needs the behavior it is the key of, as in Ref<BehaviorKey<TickBehavior>>");
            }
            behavior = Types.erasure(argument);
        } else {
            throw new IllegalStateException(entry.describe() + " can't be registered as a behavior, use a behavior class or a Ref<BehaviorKey<X>> field");
        }
        if (!Behavior.class.isAssignableFrom(behavior)) {
            throw new IllegalStateException(entry.describe() + ": " + behavior.getName() + " isn't a Behavior");
        }
        return modules.registerBehavior((Class) behavior);
    }

    @Override
    public void register(RegistrationEntry entry, Supplier<BehaviorKey> value) {
        value.get();
    }
}
