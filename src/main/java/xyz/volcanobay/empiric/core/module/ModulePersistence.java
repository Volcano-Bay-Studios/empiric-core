package xyz.volcanobay.empiric.core.module;

import xyz.volcanobay.empiric.core.attachment.Attachment;
import xyz.volcanobay.empiric.core.attachment.ModuleAttachment;
import xyz.volcanobay.empiric.core.data.DataBuffer;
import xyz.volcanobay.empiric.core.data.DataContext;
import xyz.volcanobay.empiric.core.data.Encoding;
import xyz.volcanobay.empiric.core.data.layout.KeyedFormat;

import java.util.*;
import java.util.function.Predicate;

final class ModulePersistence {

    private final ModuleSystem system;
    private final ModuleDependencies dependencies;
    private final Map<String, ModuleType<?, ?>> typesById;
    private final List<ModuleType<?, ?>> types;
    private final List<BehaviorKey<?>> behaviors;
    private final Map<String, byte[]> unreadStatics = new HashMap<>();

    ModulePersistence(ModuleSystem system, ModuleDependencies dependencies, Map<String, ModuleType<?, ?>> typesById, List<ModuleType<?, ?>> types, List<BehaviorKey<?>> behaviors) {
        this.system = system;
        this.dependencies = dependencies;
        this.typesById = typesById;
        this.types = types;
        this.behaviors = behaviors;
    }

    void trackDormant(String id, ModuleHolder holder) {
        ModuleSystem.SideState state = system.state(holder.attachment().side());
        if (state != null) {
            state.dormantHolders.computeIfAbsent(id, key -> Collections.newSetFromMap(new WeakHashMap<>())).add(holder);
        }
    }

    byte[] encode(Module<?> module) {
        DataBuffer buffer = system.newBuffer();
        writeModule(buffer, module, system.specs().context(Encoding.KEYED));
        return buffer.takeBytes(buffer.readable());
    }

    void save(Attachment attachment, DataBuffer buffer, DataContext context) {
        save(attachment, buffer, context, type -> true);
    }

    int countSaved(Attachment attachment, Predicate<ModuleType<?, ?>> filter) {
        int[] count = {0};
        attachment.modules().forEach(module -> {
            if (filter.test(module.type)) {
                count[0]++;
            }
        });
        for (String id : attachment.modules().dormant().keySet()) {
            ModuleType<?, ?> type = typesById.get(id);
            if (type == null || filter.test(type)) {
                count[0]++;
            }
        }
        return count[0];
    }

    void save(Attachment attachment, DataBuffer buffer, DataContext context, Predicate<ModuleType<?, ?>> filter) {
        ModuleHolder holder = attachment.modules();
        buffer.putVarInt(countSaved(attachment, filter));
        holder.forEach(module -> {
            if (!filter.test(module.type)) {
                return;
            }
            int position = KeyedFormat.begin(buffer, module.type.id());
            writeModule(buffer, module, context);
            KeyedFormat.end(buffer, position);
        });
        for (Map.Entry<String, byte[]> entry : holder.dormant().entrySet()) {
            ModuleType<?, ?> type = typesById.get(entry.getKey());
            if (type != null && !filter.test(type)) {
                continue;
            }
            buffer.putString(entry.getKey());
            buffer.putInt(entry.getValue().length);
            buffer.putBytes(entry.getValue(), 0, entry.getValue().length);
        }
    }

    @SuppressWarnings("unchecked")
    private <M extends Module<?>> void writeModule(DataBuffer buffer, M module, DataContext context) {
        module.spec().write(buffer, module.data(), context);
        ModuleAttachment children = module.childrenIfPresent();
        if (children == null || children.modules().isEmpty()) {
            buffer.putVarInt(0);
        } else {
            save(children, buffer, context);
        }
    }

    /**
     * onLoad runs once every module is read, so @Requires fields are filled even when the sibling came later.
     */
    void load(Attachment attachment, DataBuffer buffer, DataContext context) {
        ModuleHolder holder = attachment.modules();
        int count = buffer.takeVarInt();
        List<Module<?>> loaded = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String id = buffer.takeString();
            int length = buffer.takeInt();
            ModuleType<?, ?> type = typesById.get(id);
            if (type == null || !type.enabled || type.attachmentType() != attachment.attachmentType() || holder.has(type)) {
                holder.putDormant(id, buffer.takeBytes(length));
                trackDormant(id, holder);
                continue;
            }
            Module<?> module = readSafely(attachment, type, buffer.takeBytes(length), context, false);
            if (module != null) {
                system.markUsed(attachment, type);
                loaded.add(module);
            }
        }
        for (Module<?> module : loaded) {
            dependencies.attachRequiredSafely(attachment, module.type);
        }
        for (Module<?> module : loaded) {
            if (module.attached) {
                finishLoad(module);
            }
        }
    }

    private void finishLoad(Module<?> module) {
        dependencies.fillRequires(module);
        try {
            module.onLoad();
        } catch (RuntimeException e) {
            system.reportError("onLoad of " + module.type.id() + " on " + module.attachment().attachmentType().id() + " failed", e);
        }
        system.fire(module, ModuleEvents.LOADED, null);
    }

    Module<?> readSafely(Attachment attachment, ModuleType<?, ?> type, byte[] bytes, DataContext context, boolean finish) {
        try {
            return readModule(attachment, type, system.buffer(bytes), context, finish);
        } catch (RuntimeException e) {
            Module<?> partial = attachment.modules().get(type);
            if (partial != null) {
                system.remove(partial, false);
            }
            attachment.modules().putDormant(type.id(), bytes);
            trackDormant(type.id(), attachment.modules());
            system.reportError("Couldn't read " + type.id() + " on " + attachment.attachmentType().id() + ", its data was kept dormant", e);
            return null;
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private Module readModule(Attachment attachment, ModuleType type, DataBuffer buffer, DataContext context, boolean finish) {
        Module module = type.create();
        module.init(attachment, type, behaviors.size());
        ModuleDependencies.setParent(module, ModuleDependencies.parentOf(attachment, type));
        module.spec().update(buffer, module.data(), context);
        system.install(attachment, type, module);
        load(module.children(), buffer, context);
        if (finish) {
            finishLoad(module);
        }
        return module;
    }

    void saveStatics(DataBuffer buffer, DataContext context) {
        List<ModuleType<?, ?>> withStatics = types.stream().filter(type -> !type.statics.isEmpty()).toList();
        List<String> unknown = unreadStatics.keySet().stream().filter(id -> !typesById.containsKey(id)).toList();
        buffer.putVarInt(withStatics.size() + unknown.size());
        for (ModuleType<?, ?> type : withStatics) {
            byte[] unread = unreadStatics.get(type.id());
            if (unread != null) {
                putRaw(buffer, type.id(), unread);
                continue;
            }
            int position = KeyedFormat.begin(buffer, type.id());
            type.statics.write(buffer, context);
            KeyedFormat.end(buffer, position);
        }
        for (String id : unknown) {
            putRaw(buffer, id, unreadStatics.get(id));
        }
    }

    private static void putRaw(DataBuffer buffer, String id, byte[] bytes) {
        buffer.putString(id);
        buffer.putInt(bytes.length);
        buffer.putBytes(bytes, 0, bytes.length);
    }

    void loadStatics(DataBuffer buffer, DataContext context) {
        int count = buffer.takeVarInt();
        for (int i = 0; i < count; i++) {
            String id = buffer.takeString();
            int length = buffer.takeInt();
            byte[] bytes = buffer.takeBytes(length);
            ModuleType<?, ?> type = typesById.get(id);
            if (type == null || type.statics.isEmpty()) {
                unreadStatics.put(id, bytes);
                continue;
            }
            try {
                type.statics.read(system.buffer(bytes), context);
                unreadStatics.remove(id);
            } catch (RuntimeException e) {
                unreadStatics.put(id, bytes);
                system.reportError("Couldn't read the static data of " + id + ", it will be saved unchanged", e);
            }
        }
    }
}
