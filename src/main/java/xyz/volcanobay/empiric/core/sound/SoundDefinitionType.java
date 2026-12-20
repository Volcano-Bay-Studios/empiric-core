package xyz.volcanobay.empiric.core.sound;

import xyz.volcanobay.empiric.core.data.DataException;
import xyz.volcanobay.empiric.core.data.tree.DataNode;
import xyz.volcanobay.empiric.core.entry.DataEntry;
import xyz.volcanobay.empiric.core.entry.DataEntryType;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/** Loads sound definitions from data. An entry that fails to compile is left out and listed in {@link #compileErrors()}. */
public class SoundDefinitionType extends DataEntryType<SoundGraph> {

    private final SoundNodeRegistry nodes;
    private volatile Map<String, SoundDefinition> definitions = Map.of();
    private volatile Map<String, String> compileErrors = Map.of();
    private Map<String, SoundGraph> resources = Map.of();
    private Map<String, String> resourceErrors = Map.of();
    private final Map<String, SoundGraph> overrides = new TreeMap<>();

    public SoundDefinitionType(String id, SoundNodeRegistry nodes) {
        super(id, SoundGraph.class);
        this.nodes = nodes;
        onReload(() -> {
            overrides.clear();
            compileAll();
        });
    }

    /**
     * Replaces the definitions that come from client resource packs. An entry loaded as data with the same id takes
     * priority over these. A file that can't be parsed is listed in {@link #compileErrors()}.
     */
    public synchronized void loadResources(Map<String, DataNode> files) {
        Map<String, SoundGraph> parsed = new TreeMap<>();
        Map<String, String> errors = new TreeMap<>();
        for (Map.Entry<String, DataNode> file : files.entrySet()) {
            try {
                parsed.put(file.getKey(), parse(file.getKey(), file.getValue()).value());
            } catch (RuntimeException e) {
                errors.put(file.getKey(), e.getMessage());
            }
        }
        resources = parsed;
        resourceErrors = errors;
        compileAll();
    }

    /**
     * Uses a graph for an id until the next data reload, without changing any file. Editors use this to try a draft.
     *
     * @throws xyz.volcanobay.empiric.core.data.DataException if the graph doesn't compile, leaving everything unchanged
     */
    public synchronized void override(String id, SoundGraph graph) {
        SoundDefinition.compile(graph, nodes, this::graph);
        overrides.put(id, graph);
        compileAll();
    }

    /** Removes a graph set with {@link #override}. */
    public synchronized void clearOverride(String id) {
        if (overrides.remove(id) != null) {
            compileAll();
        }
    }

    /** The graph currently used for an id, including one set with {@link #override}, or null. */
    public synchronized SoundGraph source(String id) {
        return graph(id);
    }

    private SoundGraph graph(String id) {
        SoundGraph override = overrides.get(id);
        if (override != null) {
            return override;
        }
        SoundGraph data = get(id);
        return data != null ? data : resources.get(id);
    }

    private synchronized void compileAll() {
        Set<String> ids = new TreeSet<>(resources.keySet());
        ids.addAll(overrides.keySet());
        for (DataEntry<SoundGraph> entry : entries()) {
            ids.add(entry.id());
        }
        Map<String, SoundDefinition> compiled = new TreeMap<>();
        Map<String, String> errors = new TreeMap<>(resourceErrors);
        for (String id : ids) {
            try {
                compiled.put(id, SoundDefinition.compile(graph(id), nodes, this::graph));
            } catch (DataException e) {
                errors.put(id, e.getMessage());
            }
        }
        for (Map.Entry<String, SoundDefinition> entry : compiled.entrySet()) {
            String lod = entry.getValue().graph().lod();
            if (!lod.isEmpty() && !compiled.containsKey(lod)) {
                errors.put(entry.getKey(), "Its LOD variant " + lod + " is missing, so it always plays at full detail");
            }
        }
        definitions = Collections.unmodifiableMap(compiled);
        compileErrors = Collections.unmodifiableMap(errors);
    }

    /** The compiled definition, or null if it is missing or failed to compile. */
    public SoundDefinition definition(String id) {
        return definitions.get(id);
    }

    public Map<String, SoundDefinition> definitions() {
        return definitions;
    }

    /** The message for each entry that failed to compile in the last load, by entry id. */
    public Map<String, String> compileErrors() {
        return compileErrors;
    }
}
