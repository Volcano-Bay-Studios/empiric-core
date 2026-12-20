package xyz.volcanobay.empiric.core.module;

import xyz.volcanobay.empiric.core.attachment.Attachment;
import xyz.volcanobay.empiric.core.attachment.ModuleAttachment;

import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

final class ModuleDependencies {

    private final ModuleSystem system;
    private final Map<Class<?>, List<ModuleType<?, ?>>> typesByClass;

    ModuleDependencies(ModuleSystem system, Map<Class<?>, List<ModuleType<?, ?>>> typesByClass) {
        this.system = system;
        this.typesByClass = typesByClass;
    }

    List<ModuleType<?, ?>> resolveRequires(ModuleType<?, ?> type) {
        synchronized (system) {
            return resolveRequires(type, new ArrayList<>());
        }
    }

    private List<ModuleType<?, ?>> resolveRequires(ModuleType<?, ?> type, List<ModuleType<?, ?>> path) {
        List<ModuleType<?, ?>> resolved = type.requiredTypes;
        if (resolved != null) {
            return resolved;
        }
        int start = path.indexOf(type);
        if (start >= 0) {
            StringBuilder cycle = new StringBuilder("Module dependency cycle: ");
            for (ModuleType<?, ?> member : path.subList(start, path.size())) {
                cycle.append(member.id()).append(" -> ");
            }
            throw new IllegalStateException(cycle.append(type.id()).toString());
        }
        path.add(type);
        ModuleType<?, ?>[] fieldTypes = new ModuleType<?, ?>[type.requireFields.length];
        List<ModuleType<?, ?>> merged = new ArrayList<>(type.declaredRequires());
        for (int i = 0; i < fieldTypes.length; i++) {
            fieldTypes[i] = requiredFieldType(type, type.requireFields[i]);
            if (!merged.contains(fieldTypes[i])) {
                merged.add(fieldTypes[i]);
            }
        }
        for (ModuleType<?, ?> required : fieldTypes) {
            resolveRequires(required, path);
        }
        path.remove(path.size() - 1);
        type.fieldTypes = fieldTypes;
        type.requiredTypes = List.copyOf(merged);
        return type.requiredTypes;
    }

    private ModuleType<?, ?> requiredFieldType(ModuleType<?, ?> type, ModuleDependency field) {
        List<ModuleType<?, ?>> found = typesByClass.get(field.type());
        if (found == null || found.isEmpty()) {
            throw new IllegalStateException(type.id() + " requires " + field.type().getName() + ", which isn't registered as a module type");
        }
        if (found.size() > 1) {
            throw new IllegalStateException(type.id() + " requires " + field.type().getName() + " in " + field.name() + ", which has several module types: " + found.stream().map(ModuleType::id).toList());
        }
        ModuleType<?, ?> required = found.get(0);
        if (required.attachmentType() != type.attachmentType()) {
            throw new IllegalStateException(type.id() + " requires " + required.id() + ", which attaches to " + required.attachmentType().id() + " and not " + type.attachmentType().id());
        }
        return required;
    }

    List<ModuleType<?, ?>> linkedTypes(ModuleType<?, ?> type) {
        List<ModuleType<?, ?>> found = new ArrayList<>();
        collectLinked(type, type, found);
        return found;
    }

    private void collectLinked(ModuleType<?, ?> root, ModuleType<?, ?> type, List<ModuleType<?, ?>> found) {
        List<ModuleType<?, ?>> direct = new ArrayList<>();
        if (type.requireFields.length > 0) {
            resolveRequires(type);
            direct.addAll(Arrays.asList(type.fieldTypes));
        }
        direct.addAll(parentTypes(type));
        for (ModuleType<?, ?> linked : direct) {
            if (linked != root && !found.contains(linked)) {
                found.add(linked);
                collectLinked(root, linked, found);
            }
        }
    }

    List<ModuleType<?, ?>> parentTypes(ModuleType<?, ?> type) {
        List<ModuleType<?, ?>> parents = new ArrayList<>();
        for (ModuleDependency field : type.parentFields) {
            Class<?> fieldType = field.type();
            if (fieldType == Module.class || Modifier.isAbstract(fieldType.getModifiers())) {
                continue;
            }
            List<ModuleType<?, ?>> found = typesByClass.get(fieldType);
            if (found != null && found.size() == 1 && found.get(0) != type && !parents.contains(found.get(0))) {
                parents.add(found.get(0));
            }
        }
        return parents;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    void attachRequired(Attachment attachment, ModuleType type) {
        if (type.requireFields.length == 0) {
            return;
        }
        resolveRequires(type);
        for (ModuleType required : type.fieldTypes) {
            system.attach(attachment, required);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    void attachRequiredSafely(Attachment attachment, ModuleType type) {
        if (type.requireFields.length == 0) {
            return;
        }
        resolveRequires(type);
        for (ModuleType required : type.fieldTypes) {
            if (!attachment.modules().has(required)) {
                system.attachSafely(attachment, required);
            }
        }
    }

    void fillRequires(Module<?> module) {
        ModuleType<?, ?> type = module.type;
        if (type.requireFields.length == 0) {
            return;
        }
        resolveRequires(type);
        ModuleHolder holder = module.attachment.modules();
        for (int i = 0; i < type.requireFields.length; i++) {
            type.requireFields[i].set(module, holder.get(type.fieldTypes[i]));
        }
    }

    static Module<?> parentOf(Attachment attachment, ModuleType<?, ?> type) {
        if (type.parentFields.length == 0) {
            return null;
        }
        if (!(attachment instanceof ModuleAttachment children)) {
            throw new IllegalStateException(type.id() + " has a @Parent field, so it can only be attached under another module and not to " + attachment.attachmentType().id());
        }
        Module<?> parent = children.parent();
        for (ModuleDependency field : type.parentFields) {
            if (!field.type().isInstance(parent)) {
                throw new IllegalStateException(field.name() + " needs a " + field.type().getName() + " parent, but the parent of " + type.id() + " is a " + parent.getClass().getName());
            }
        }
        return parent;
    }

    static void setParent(Module<?> module, Module<?> parent) {
        for (ModuleDependency field : module.type.parentFields) {
            field.set(module, parent);
        }
    }

    static void clearDependencies(Module<?> module) {
        for (ModuleDependency field : module.type.requireFields) {
            field.set(module, null);
        }
        for (ModuleDependency field : module.type.parentFields) {
            field.set(module, null);
        }
    }

    static boolean requiresField(ModuleType<?, ?> type, ModuleType<?, ?> required) {
        ModuleType<?, ?>[] fieldTypes = type.fieldTypes;
        if (fieldTypes == null) {
            return false;
        }
        for (ModuleType<?, ?> fieldType : fieldTypes) {
            if (fieldType == required) {
                return true;
            }
        }
        return false;
    }
}
