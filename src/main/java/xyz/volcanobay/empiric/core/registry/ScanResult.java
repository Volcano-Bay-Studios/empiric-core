package xyz.volcanobay.empiric.core.registry;

import org.objectweb.asm.Type;

import java.util.*;

/**
 * What a {@link ClassScanner} found, without having loaded any class. Class names use dots.
 */
public record ScanResult(List<ScannedClass> classes, List<ScannedElement> elements, List<ScannedMethod> methods) {

    static final String REGISTER_DESC = Type.getDescriptor(Register.class);
    static final String REGISTERS_DESC = Type.getDescriptor(Registers.class);
    static final String NAMESPACE_DESC = Type.getDescriptor(Namespace.class);
    static final String CALLBACK_DESC = Type.getDescriptor(RegisterCallback.class);
    static final String CREATE_REGISTRY_DESC = Type.getDescriptor(CreateRegistry.class);

    /**
     * A scanned class that carries a relevant annotation. {@code namespace} is its own {@link Namespace} and
     * {@code packageNamespace} the one of its package, both null if there is none.
     */
    public record ScannedClass(String name, String superName, String[] interfaces, boolean annotation, String namespace,
                               String packageNamespace) {
    }

    /**
     * One annotation occurrence. Arrays are lists and nested annotations are maps. Values an annotation leaves at
     * its default aren't in the map.
     */
    public record ScannedElement(String className, Kind kind, String member, String descriptor, String annotationDesc,
                                 Map<String, Object> values, String namespace) {

        public enum Kind {
            CLASS, FIELD, METHOD
        }
    }

    /**
     * A method of a scanned class that carries annotations, with the descriptors of those annotations.
     */
    public record ScannedMethod(String className, String name, String descriptor, boolean isStatic,
                                List<String> annotationDescs) {
    }

    public ScanResult(List<ScannedClass> classes, List<ScannedElement> elements, List<ScannedMethod> methods) {
        this.classes = List.copyOf(classes);
        this.elements = List.copyOf(elements);
        this.methods = List.copyOf(methods);
    }

    /**
     * Combines the results of several scans, sorted by class name, with members in declaration order. A class that
     * several scans found counts once.
     */
    public static ScanResult merge(ScanResult... results) {
        List<ScannedClass> classes = new ArrayList<>();
        List<ScannedElement> elements = new ArrayList<>();
        List<ScannedMethod> methods = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (ScanResult result : results) {
            Set<String> added = new HashSet<>();
            for (ScannedClass scanned : result.classes) {
                if (seen.add(scanned.name())) {
                    added.add(scanned.name());
                    classes.add(scanned);
                }
            }
            for (ScannedElement element : result.elements) {
                if (added.contains(element.className())) {
                    elements.add(element);
                }
            }
            for (ScannedMethod method : result.methods) {
                if (added.contains(method.className())) {
                    methods.add(method);
                }
            }
        }
        return sorted(classes, elements, methods);
    }

    ScanResult without(ScanResult other) {
        Set<String> names = new HashSet<>();
        for (ScannedClass scanned : other.classes) {
            names.add(scanned.name());
        }
        List<ScannedClass> remainingClasses = new ArrayList<>();
        for (ScannedClass scanned : classes) {
            if (!names.contains(scanned.name())) {
                remainingClasses.add(scanned);
            }
        }
        List<ScannedElement> remainingElements = new ArrayList<>();
        for (ScannedElement element : elements) {
            if (!names.contains(element.className())) {
                remainingElements.add(element);
            }
        }
        List<ScannedMethod> remainingMethods = new ArrayList<>();
        for (ScannedMethod method : methods) {
            if (!names.contains(method.className())) {
                remainingMethods.add(method);
            }
        }
        return new ScanResult(remainingClasses, remainingElements, remainingMethods);
    }

    static ScanResult sorted(List<ScannedClass> classes, List<ScannedElement> elements, List<ScannedMethod> methods) {
        classes.sort(Comparator.comparing(ScannedClass::name));
        elements.sort(Comparator.comparing(ScannedElement::className));
        methods.sort(Comparator.comparing(ScannedMethod::className));
        return new ScanResult(classes, elements, methods);
    }

    /**
     * The elements as plain registration, callback and registry creation elements. Meta annotations become
     * {@link Register} elements with merged values and unknown annotations are dropped.
     */
    public List<ScannedElement> resolve() {
        return resolve(this);
    }

    /**
     * Like {@link #resolve()}, with meta annotations also looked up in {@code definitions}.
     */
    public List<ScannedElement> resolve(ScanResult definitions) {
        Set<String> annotationTypes = new HashSet<>();
        for (ScannedClass scanned : definitions.classes) {
            if (scanned.annotation()) {
                annotationTypes.add(scanned.name());
            }
        }
        Map<String, List<Map<String, Object>>> metas = definitions.metaAnnotations();
        List<ScannedElement> resolved = new ArrayList<>();
        for (ScannedElement element : elements) {
            if (annotationTypes.contains(element.className())) {
                continue;
            }
            String desc = element.annotationDesc();
            if (desc.equals(REGISTER_DESC) || desc.equals(CALLBACK_DESC) || desc.equals(CREATE_REGISTRY_DESC)) {
                resolved.add(element);
                continue;
            }
            List<Map<String, Object>> definitionsOfMeta = metas.get(className(desc));
            if (definitionsOfMeta == null) {
                continue;
            }
            for (Map<String, Object> meta : definitionsOfMeta) {
                Map<String, Object> merged = new LinkedHashMap<>(meta);
                Object value = element.values().get("value");
                if (value instanceof String) {
                    merged.put("value", value);
                }
                Object variant = element.values().get("variant");
                if (variant instanceof String text && !text.isEmpty()) {
                    merged.put("variant", variant);
                }
                resolved.add(new ScannedElement(element.className(), element.kind(), element.member(), element.descriptor(), REGISTER_DESC, merged, element.namespace()));
            }
        }
        return resolved;
    }

    /**
     * Class names of the annotation types that carry {@link Register}, mapped to those values.
     */
    Map<String, List<Map<String, Object>>> metaAnnotations() {
        Set<String> annotationTypes = new HashSet<>();
        for (ScannedClass scanned : classes) {
            if (scanned.annotation()) {
                annotationTypes.add(scanned.name());
            }
        }
        Map<String, List<Map<String, Object>>> metas = new HashMap<>();
        for (ScannedElement element : elements) {
            if (element.kind() == ScannedElement.Kind.CLASS && element.annotationDesc().equals(REGISTER_DESC) && annotationTypes.contains(element.className())) {
                metas.computeIfAbsent(element.className(), name -> new ArrayList<>()).add(element.values());
            }
        }
        return metas;
    }

    static String className(String desc) {
        return desc.substring(1, desc.length() - 1).replace('/', '.');
    }
}
