package xyz.volcanobay.empiric.core;

import xyz.volcanobay.empiric.core.data.SpecFactory;
import xyz.volcanobay.empiric.core.data.SpecRegistry;
import xyz.volcanobay.empiric.core.data.spec.DefaultSpecs;
import xyz.volcanobay.empiric.core.attachment.AttachmentType;
import xyz.volcanobay.empiric.core.entry.DataEntrySystem;
import xyz.volcanobay.empiric.core.entry.DataEntryType;
import xyz.volcanobay.empiric.core.module.ModuleSystem;
import xyz.volcanobay.empiric.core.module.Side;
import xyz.volcanobay.empiric.core.plugin.EmpiricPlugin;
import xyz.volcanobay.empiric.core.registry.*;
import xyz.volcanobay.empiric.core.system.EmpiricSystem;
import xyz.volcanobay.empiric.core.system.SystemAdapter;
import xyz.volcanobay.empiric.core.circuit.NodeTypes;
import xyz.volcanobay.empiric.core.circuit.Nodes;
import xyz.volcanobay.empiric.core.system.SystemScheduler;
import xyz.volcanobay.empiric.core.ui.UiRegistry;
import xyz.volcanobay.empiric.core.ui.blueprint.Blueprints;
import xyz.volcanobay.empiric.core.ui.blueprint.WidgetType;
import xyz.volcanobay.empiric.core.ui.graph.GraphPalette;

import java.util.*;

public final class EmpiricEngine {

    private final UiRegistry ui = new UiRegistry();
    private final SpecRegistry specs;
    private final ModuleSystem modules;
    private final DataEntrySystem data;
    private final RegistrySystem registries;
    private final ModuleTypeAdapter moduleTypes;
    private final SystemScheduler systems;
    private final Set<RegistrationAdapter<?>> specAdapters = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<RegistrationAdapter<?>> dataAdapters = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<RegistrationAdapter<?>> attachmentAdapters = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<RegistrationAdapter<?>> behaviorAdapters = Collections.newSetFromMap(new IdentityHashMap<>());
    private boolean bootstrapped;

    /**
     * Creates an engine with the built-in adapters bound. Only the meta annotations' definitions are scanned for the system and node adapters, because reading one class through its loader works inside any jar.
     */
    public EmpiricEngine() {
        this.specs = new SpecRegistry();
        DefaultSpecs.register(specs);
        this.modules = new ModuleSystem(specs);
        this.data = new DataEntrySystem(specs);
        this.registries = new RegistrySystem();
        this.moduleTypes = new ModuleTypeAdapter(modules);
        this.registries.bindAdapter(moduleTypes, true);
        this.systems = new SystemScheduler(this);
        this.registries.bindAdapter(new SystemAdapter(systems), true);
        this.registries.bindAdapter(new NodeTypes.Adapter(), true);
        bindPhased(specAdapters, new SpecAdapter(specs));
        bindPhased(specAdapters, SimpleRegistryAdapter.of("empiric-core:spec_factory", SpecFactory.class, (entry, factory) -> specs.register(factory))
                .ids((entry, factory) -> entry.memberId() == null ? null : "empiric-core:" + entry.memberId()));
        bindPhased(specAdapters, new PolymorphicAdapter(specs));
        bindPhased(dataAdapters, SimpleRegistryAdapter.of("empiric-core:data_entry_type", DataEntryType.class, (entry, type) -> data.register(type)).named(DataEntryType::id));
        bindPhased(attachmentAdapters, SimpleRegistryAdapter.of("empiric-core:attachment_type", AttachmentType.class, (entry, type) -> modules.registerAttachment(type)).named(AttachmentType::id));
        bindPhased(behaviorAdapters, new BehaviorAdapter(modules));
        this.registries.bindAdapter(SimpleRegistryAdapter.of("empiric-core:widget_type", WidgetType.class, (entry, type) -> ui.registerWidget(type)).named(WidgetType::id), true);
        this.registries.bindAdapter(SimpleRegistryAdapter.of("empiric-core:graph_palette", GraphPalette.class, (entry, palette) -> {
            if (ui.palette(palette.id()) == null) {
                ui.registerPalette(palette);
            }
        }).named(GraphPalette::id).created(entry -> GraphPalette.register(ui, entry.id())), true);
        this.registries.bindAdapter(SimpleRegistryAdapter.of("empiric-core:blueprint_action", Blueprints.ActionType.class, (entry, action) -> {
            if (ui.action(entry.path()) != null) {
                throw new IllegalStateException(entry + ": the blueprint action " + entry.path() + " is already registered");
            }
            ui.registerAction(entry.path(), action);
        }), true);
        ClassScanner definitions = new ClassScanner();
        definitions.scanClass(EmpiricSystem.class.getName(), EmpiricSystem.class.getClassLoader(), "empiric_core");
        definitions.scanClass(Nodes.class.getName(), Nodes.class.getClassLoader(), "empiric_core");
        this.registries.addScan(definitions.result());
    }

    private void bindPhased(Set<RegistrationAdapter<?>> phase, RegistrationAdapter<?> adapter) {
        registries.bindAdapter(adapter, true);
        phase.add(adapter);
    }

    /**
     * This engine's widget types, blueprint actions, layouts and graph palettes.
     */
    public UiRegistry ui() {
        return ui;
    }

    public SpecRegistry specs() {
        return specs;
    }

    public ModuleSystem modules() {
        return modules;
    }

    public DataEntrySystem data() {
        return data;
    }

    public RegistrySystem registries() {
        return registries;
    }

    /**
     * The adapter that registers module types, where module kinds are bound for module classes with {@code @Register}.
     */
    public ModuleTypeAdapter moduleTypes() {
        return moduleTypes;
    }

    /**
     * Runs {@link xyz.volcanobay.empiric.core.system.EmpiricSystem} classes. See {@link SystemScheduler}.
     */
    public SystemScheduler systems() {
        return systems;
    }

    /**
     * Shortcut for {@code systems().devMode(devMode)}.
     */
    public void devMode(boolean devMode) {
        systems.devMode(devMode);
    }

    /**
     * Shortcut for {@code registries().scan(anchor, defaultNamespace)}.
     */
    public void scan(Class<?> anchor, String defaultNamespace) {
        registries.scan(anchor, defaultNamespace);
    }

    public boolean isBootstrapped() {
        return bootstrapped;
    }

    public synchronized void bootstrap(EmpiricPlugin platform, List<? extends EmpiricPlugin> plugins) {
        if (bootstrapped) {
            throw new IllegalStateException("Empiric core was already bootstrapped");
        }
        List<EmpiricPlugin> all = new ArrayList<>();
        if (platform != null) {
            all.add(platform);
        }
        all.addAll(plugins);
        for (EmpiricPlugin plugin : all) {
            plugin.registerSpecs(specs);
        }
        registries.run(specAdapters::contains, false);
        for (EmpiricPlugin plugin : all) {
            plugin.registerData(data);
        }
        registries.run(dataAdapters::contains, false);
        for (EmpiricPlugin plugin : all) {
            plugin.registerAttachments(modules);
        }
        registries.run(attachmentAdapters::contains, false);
        for (EmpiricPlugin plugin : all) {
            plugin.registerBehaviors(modules);
        }
        registries.run(behaviorAdapters::contains, false);
        for (EmpiricPlugin plugin : all) {
            plugin.registerModules(modules);
        }
        registries.run(registries::isCore);
        specs.freeze();
        modules.freeze();
        data.freeze();
        systems.build();
        bootstrapped = true;
    }

    public void bootstrap(List<? extends EmpiricPlugin> plugins) {
        bootstrap(null, plugins);
    }
}
