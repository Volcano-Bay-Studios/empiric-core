package xyz.volcanobay.empiric.core.ui;

import xyz.volcanobay.empiric.core.ui.bind.UiException;
import xyz.volcanobay.empiric.core.ui.blueprint.BlueprintNode;
import xyz.volcanobay.empiric.core.ui.blueprint.Blueprints;
import xyz.volcanobay.empiric.core.ui.blueprint.WidgetType;
import xyz.volcanobay.empiric.core.ui.blueprint.WidgetTypes;
import xyz.volcanobay.empiric.core.ui.graph.GraphPalette;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * One engine's widget types, blueprint actions, layout lookup and graph palettes, from
 * {@link xyz.volcanobay.empiric.core.EmpiricEngine#ui()}. The static methods on {@link WidgetTypes},
 * {@link Blueprints} and {@link GraphPalette} use the default engine's.
 */
public final class UiRegistry {

    private final Map<String, WidgetType<?>> widgetTypes = new LinkedHashMap<>();
    private final Map<String, Blueprints.ActionType> actions = new ConcurrentHashMap<>();
    private final Map<String, GraphPalette> palettes = new ConcurrentHashMap<>();
    private volatile Function<String, BlueprintNode> layouts = id -> null;

    public UiRegistry() {
        WidgetTypes.registerCore(this);
        Blueprints.registerCore(this);
    }

    public synchronized <W extends Widget> WidgetType<W> registerWidget(WidgetType<W> type) {
        if (widgetTypes.containsKey(type.id())) {
            throw new UiException("Widget type " + type.id() + " is already registered");
        }
        widgetTypes.put(type.id(), type);
        return type;
    }

    public synchronized WidgetType<?> widget(String id) {
        return widgetTypes.get(id);
    }

    public synchronized Collection<WidgetType<?>> widgets() {
        return Collections.unmodifiableCollection(List.copyOf(widgetTypes.values()));
    }

    public void registerAction(String name, Blueprints.ActionType type) {
        actions.put(name, type);
    }

    public Blueprints.ActionType action(String name) {
        return actions.get(name);
    }

    public List<String> actions() {
        return List.copyOf(actions.keySet());
    }

    /**
     * Where layouts are looked up by id. The mod points this at its loaded layout files.
     */
    public void layouts(Function<String, BlueprintNode> layouts) {
        this.layouts = layouts;
    }

    public BlueprintNode layout(String id) {
        return layouts.apply(id);
    }

    public GraphPalette registerPalette(GraphPalette palette) {
        if (palettes.putIfAbsent(palette.id(), palette) != null) {
            throw new UiException("Graph palette " + palette.id() + " is already registered");
        }
        return palette;
    }

    public GraphPalette palette(String id) {
        return palettes.get(id);
    }
}
