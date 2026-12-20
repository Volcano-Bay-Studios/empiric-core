package xyz.volcanobay.empiric.core.registry;

import org.objectweb.asm.Type;

import java.lang.annotation.Annotation;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Constructor;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * One thing to register, with what registration adapters need to build and register it.
 */
public final class RegistrationEntry {

    public enum Kind {
        CLASS, METHOD, FIELD, REF_FIELD, CALLBACK
    }

    private final RegistrySystem system;
    private final Kind source;
    private final Class<?> owner;
    private final Class<?> sourceClass;
    final Member member;
    String id;
    String namespace;
    String path;
    String variant = "";
    String registry;
    java.lang.reflect.Type targetType;
    java.lang.reflect.Type produced;
    RegistrationAdapter<Object> adapter;
    Ref<Object> ref = Ref.create();
    final List<String> after = new ArrayList<>();
    boolean submitted;
    boolean created;
    boolean preloaded;
    Object value;

    RegistrationEntry(RegistrySystem system, Kind source, Class<?> owner, Class<?> sourceClass, Member member) {
        this.system = system;
        this.source = source;
        this.owner = owner;
        this.sourceClass = sourceClass;
        this.member = member;
    }

    void assignId(String id) {
        int colon = id.indexOf(':');
        this.id = id;
        this.namespace = id.substring(0, colon);
        this.path = id.substring(colon + 1);
        ref.bindId(id);
    }

    /**
     * The id as {@code namespace:path}.
     */
    public String id() {
        return id;
    }

    public String namespace() {
        return namespace;
    }

    public String path() {
        return path;
    }

    /**
     * Whether an object's own id is this entry's id, or its path when the object's id has no namespace.
     */
    public String memberId() {
        return member == null ? null : member.getDeclaringClass().getName() + "." + member.getName();
    }

    public boolean isNamed(String ownId) {
        return ownId.equals(id) || ownId.equals(path);
    }

    public String variant() {
        return variant;
    }

    public String registry() {
        return registry;
    }

    public Kind source() {
        return source;
    }

    /**
     * The class that declares the annotated element.
     */
    public Class<?> owner() {
        return owner;
    }

    /**
     * The annotated class for a class entry, the raw class of the Ref's type argument for a Ref field, or else the
     * raw type of the value.
     */
    public Class<?> sourceClass() {
        return sourceClass;
    }

    /**
     * The type argument of the Ref for a Ref field entry, otherwise the type of the value.
     */
    public java.lang.reflect.Type targetType() {
        return targetType;
    }

    /**
     * Looks for the annotation on the annotated element, then on its owner class.
     */
    public <A extends Annotation> A annotation(Class<A> type) {
        A found = element().getAnnotation(type);
        if (found != null) {
            return found;
        }
        return owner.getAnnotation(type);
    }

    public boolean has(Class<? extends Annotation> type) {
        return annotation(type) != null;
    }

    private AnnotatedElement element() {
        if (source == Kind.CLASS) {
            return sourceClass;
        }
        return member == null ? owner : (AnnotatedElement) member;
    }

    /**
     * The entry's own ref. A Ref field entry fills the field's ref, which is this one.
     */
    public Ref<?> ref() {
        return ref;
    }

    /**
     * Calls the static method in the owner class, or in the source class, annotated with the marker. The method's
     * first parameters take {@code leading}, a String parameter gets the variant and other parameters are injected.
     *
     * @return null if there is no such method
     * @throws IllegalStateException if there are several
     */
    public <R> R hook(Class<? extends Annotation> marker, Class<R> returnType) {
        return hook(marker, returnType, new Object[0]);
    }

    @SuppressWarnings("unchecked")
    public <R> R hook(Class<? extends Annotation> marker, Class<R> returnType, Object... leading) {
        String desc = Type.getDescriptor(marker);
        Method found = null;
        List<Class<?>> classes = owner == sourceClass ? List.of(owner) : List.of(owner, sourceClass);
        for (Class<?> cls : classes) {
            for (Method method : system.hooks(cls, desc)) {
                if (!returnType.isAssignableFrom(method.getReturnType())) {
                    continue;
                }
                if (found != null) {
                    throw new IllegalStateException(describe() + " has more than one @" + marker.getSimpleName() + " method, " + found.toGenericString() + " and " + method.toGenericString());
                }
                found = method;
            }
        }
        if (found == null) {
            return null;
        }
        Object[] arguments = system.injection().arguments(this, found, leading, true, null);
        return (R) Injection.invoke(found, arguments);
    }

    /**
     * Creates an instance with the constructor that takes the most parameters, where the first parameters accept
     * {@code leading} and all the others can be injected.
     */
    public <R> R construct(Class<R> type, Object... leading) {
        Constructor<?> constructor = system.injection().pick(this, type, leading);
        Object[] arguments = system.injection().arguments(this, constructor, leading, false, null);
        return type.cast(Injection.newInstance(constructor, arguments));
    }

    /**
     * Resolves one dependency by its type. Its entry has to be registered already.
     */
    public <V> V inject(Class<V> type) {
        Injection.Target target = system.injection().resolve(this, type, null, "Type " + type.getName());
        if (target.lazy()) {
            return type.cast(target.entry().ref);
        }
        if (!target.entry().ref.isBound()) {
            throw new IllegalStateException(describe() + " needs " + target.entry().describe() + ", which isn't registered yet. Take it as Ref<T> or Supplier<T> if it registers later");
        }
        return type.cast(target.entry().ref.get());
    }

    String describe() {
        if (source == Kind.CALLBACK && member != null) {
            return owner.getName() + "#" + member.getName();
        }
        return id == null ? owner.getName() : id;
    }

    @Override
    public String toString() {
        return describe();
    }
}
