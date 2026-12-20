package xyz.volcanobay.empiric.core.registry;

import org.objectweb.asm.*;
import xyz.volcanobay.empiric.core.registry.ScanResult.ScannedClass;
import xyz.volcanobay.empiric.core.registry.ScanResult.ScannedElement;
import xyz.volcanobay.empiric.core.registry.ScanResult.ScannedMethod;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.Array;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Reads annotations out of class files without loading the classes. Collect the findings with {@link #result()}.
 * <p>
 * Every scan call takes the namespace for the classes it reads, which is the default for ids that leave one out.
 */
public final class ClassScanner {

    private final List<ScannedClass> classes = new ArrayList<>();
    private final List<ScannedElement> elements = new ArrayList<>();
    private final List<ScannedMethod> methods = new ArrayList<>();
    private final Map<String, String> packageNamespaces = new HashMap<>();

    public void scan(InputStream classFile, String namespace) {
        try {
            ClassReader reader = new ClassReader(classFile);
            reader.accept(new Collector(namespace), ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public void scan(Path root, String namespace) {
        scan(root, "", namespace);
    }

    /**
     * Scans a directory, or a jar or zip, for classes in the package and its subpackages.
     *
     * @param packagePrefix a package name such as {@code com.example}, or empty for every package
     */
    public void scan(Path root, String packagePrefix, String namespace) {
        try {
            if (Files.isDirectory(root)) {
                scanTree(root, packagePrefix, namespace);
                return;
            }
            try (FileSystem fileSystem = FileSystems.newFileSystem(root)) {
                for (Path base : fileSystem.getRootDirectories()) {
                    scanTree(base, packagePrefix, namespace);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public void scanClass(String className, ClassLoader loader, String namespace) {
        try (InputStream stream = loader.getResourceAsStream(className.replace('.', '/') + ".class")) {
            if (stream == null) {
                throw new IllegalArgumentException("No class file for " + className);
            }
            scan(stream, namespace);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void scanTree(Path base, String packagePrefix, String namespace) throws IOException {
        List<Path> files;
        try (Stream<Path> walk = Files.walk(base)) {
            files = walk.filter(path -> path.toString().endsWith(".class")).sorted().toList();
        }
        for (Path file : files) {
            StringBuilder name = new StringBuilder();
            for (Path part : base.relativize(file)) {
                if (!name.isEmpty()) {
                    name.append('/');
                }
                name.append(part);
            }
            String internal = name.substring(0, name.length() - ".class".length());
            if (internal.startsWith("META-INF/")) {
                continue;
            }
            String dotted = internal.replace('/', '.');
            if (!packagePrefix.isEmpty() && !dotted.startsWith(packagePrefix + ".")) {
                continue;
            }
            try (InputStream stream = Files.newInputStream(file)) {
                scan(stream, namespace);
            }
        }
    }

    /**
     * Everything found so far, sorted by class name, with members in declaration order.
     */
    public ScanResult result() {
        List<ScannedClass> sortedClasses = new ArrayList<>();
        for (ScannedClass scanned : classes) {
            int dot = scanned.name().lastIndexOf('.');
            String packageName = dot < 0 ? "" : scanned.name().substring(0, dot);
            sortedClasses.add(new ScannedClass(scanned.name(), scanned.superName(), scanned.interfaces(), scanned.annotation(), scanned.namespace(), packageNamespaces.get(packageName)));
        }
        return ScanResult.sorted(sortedClasses, new ArrayList<>(elements), new ArrayList<>(methods));
    }

    private static boolean ignored(String desc) {
        return desc.startsWith("Ljava/") || desc.startsWith("Lkotlin/") || desc.startsWith("Ljdk/");
    }

    private static Object convert(Object value) {
        if (value instanceof Type type) {
            return type.getClassName();
        }
        if (value != null && value.getClass().isArray()) {
            int length = Array.getLength(value);
            List<Object> list = new ArrayList<>(length);
            for (int i = 0; i < length; i++) {
                list.add(Array.get(value, i));
            }
            return list;
        }
        return value;
    }

    private final class Collector extends ClassVisitor {

        private final String namespace;
        private String name;
        private String superName;
        private String[] interfaces;
        private boolean annotation;
        private String classNamespace;
        private boolean packageInfo;
        private final List<ScannedElement> found = new ArrayList<>();
        private final List<ScannedMethod> foundMethods = new ArrayList<>();

        Collector(String namespace) {
            super(Opcodes.ASM9);
            this.namespace = namespace;
        }

        @Override
        public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
            this.name = name.replace('/', '.');
            this.superName = superName == null ? null : superName.replace('/', '.');
            String[] names = new String[interfaces.length];
            for (int i = 0; i < names.length; i++) {
                names[i] = interfaces[i].replace('/', '.');
            }
            this.interfaces = names;
            this.annotation = (access & Opcodes.ACC_ANNOTATION) != 0;
            this.packageInfo = this.name.endsWith("package-info");
        }

        @Override
        public AnnotationVisitor visitAnnotation(String desc, boolean visible) {
            if (!visible) {
                return null;
            }
            return new MapCollector(values -> record(desc, values, ScannedElement.Kind.CLASS, null, null));
        }

        @Override
        public FieldVisitor visitField(int access, String fieldName, String descriptor, String signature, Object value) {
            return new FieldVisitor(Opcodes.ASM9) {
                @Override
                public AnnotationVisitor visitAnnotation(String desc, boolean visible) {
                    if (!visible) {
                        return null;
                    }
                    return new MapCollector(values -> record(desc, values, ScannedElement.Kind.FIELD, fieldName, descriptor));
                }
            };
        }

        @Override
        public MethodVisitor visitMethod(int access, String methodName, String descriptor, String signature, String[] exceptions) {
            List<String> descs = new ArrayList<>();
            return new MethodVisitor(Opcodes.ASM9) {
                @Override
                public AnnotationVisitor visitAnnotation(String desc, boolean visible) {
                    if (!visible) {
                        return null;
                    }
                    if (!ignored(desc)) {
                        descs.add(desc);
                    }
                    return new MapCollector(values -> record(desc, values, ScannedElement.Kind.METHOD, methodName, descriptor));
                }

                @Override
                public void visitEnd() {
                    if (!descs.isEmpty()) {
                        foundMethods.add(new ScannedMethod(name, methodName, descriptor, (access & Opcodes.ACC_STATIC) != 0, List.copyOf(descs)));
                    }
                }
            };
        }

        @SuppressWarnings("unchecked")
        private void record(String desc, Map<String, Object> values, ScannedElement.Kind kind, String member, String descriptor) {
            if (desc.equals(ScanResult.NAMESPACE_DESC)) {
                if (kind == ScannedElement.Kind.CLASS) {
                    classNamespace = (String) values.get("value");
                }
                return;
            }
            if (ignored(desc)) {
                return;
            }
            if (desc.equals(ScanResult.REGISTERS_DESC)) {
                Object registers = values.get("value");
                if (registers instanceof List<?> list) {
                    for (Object register : list) {
                        found.add(new ScannedElement(name, kind, member, descriptor, ScanResult.REGISTER_DESC, (Map<String, Object>) register, namespace));
                    }
                }
                return;
            }
            found.add(new ScannedElement(name, kind, member, descriptor, desc, values, namespace));
        }

        @Override
        public void visitEnd() {
            if (packageInfo) {
                if (classNamespace != null) {
                    int dot = name.lastIndexOf('.');
                    packageNamespaces.put(dot < 0 ? "" : name.substring(0, dot), classNamespace);
                }
                return;
            }
            if (found.isEmpty() && classNamespace == null) {
                return;
            }
            classes.add(new ScannedClass(name, superName, interfaces, annotation, classNamespace, null));
            elements.addAll(found);
            methods.addAll(foundMethods);
        }
    }

    private static final class MapCollector extends AnnotationVisitor {

        private final Map<String, Object> values = new LinkedHashMap<>();
        private final Consumer<Map<String, Object>> done;

        MapCollector(Consumer<Map<String, Object>> done) {
            super(Opcodes.ASM9);
            this.done = done;
        }

        @Override
        public void visit(String name, Object value) {
            values.put(name, convert(value));
        }

        @Override
        public void visitEnum(String name, String descriptor, String value) {
            values.put(name, value);
        }

        @Override
        public AnnotationVisitor visitAnnotation(String name, String descriptor) {
            return new MapCollector(nested -> values.put(name, nested));
        }

        @Override
        public AnnotationVisitor visitArray(String name) {
            return new ListCollector(list -> values.put(name, list));
        }

        @Override
        public void visitEnd() {
            done.accept(values);
        }
    }

    private static final class ListCollector extends AnnotationVisitor {

        private final List<Object> list = new ArrayList<>();
        private final Consumer<List<Object>> done;

        ListCollector(Consumer<List<Object>> done) {
            super(Opcodes.ASM9);
            this.done = done;
        }

        @Override
        public void visit(String name, Object value) {
            list.add(convert(value));
        }

        @Override
        public void visitEnum(String name, String descriptor, String value) {
            list.add(value);
        }

        @Override
        public AnnotationVisitor visitAnnotation(String name, String descriptor) {
            return new MapCollector(list::add);
        }

        @Override
        public AnnotationVisitor visitArray(String name) {
            return new ListCollector(list::add);
        }

        @Override
        public void visitEnd() {
            done.accept(list);
        }
    }
}
