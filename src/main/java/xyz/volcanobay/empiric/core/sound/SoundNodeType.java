package xyz.volcanobay.empiric.core.sound;

import xyz.volcanobay.empiric.core.data.value.DataObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToIntFunction;

/**
 * Describes a kind of node, with its inputs, outputs and parameters. Inputs can change while a sound plays. Parameters
 * are fixed when the definition is compiled. A type with no declared output has one called {@code out}.
 */
public final class SoundNodeType {

    private static final List<String> DEFAULT_OUTPUTS = List.of("out");

    private final String id;
    private final Factory factory;
    private final List<String> inputs = new ArrayList<>();
    private final List<Float> defaults = new ArrayList<>();
    private final List<String> outputs = new ArrayList<>();
    private final Set<String> params = new LinkedHashSet<>();
    private final Map<String, Double> paramDefaults = new HashMap<>();
    private ToIntFunction<DataObject> memory = params -> 0;
    private int gateInput = -1;

    private SoundNodeType(String id, Factory factory) {
        this.id = id;
        this.factory = factory;
    }

    public static SoundNodeType of(String id, Factory factory) {
        return new SoundNodeType(id, factory);
    }

    public SoundNodeType input(String name, float defaultValue) {
        inputs.add(name);
        defaults.add(defaultValue);
        return this;
    }

    /** Adds an input that follows the voice's gate unless it is connected to something else. */
    public SoundNodeType gate(String name) {
        gateInput = inputs.size();
        return input(name, 0);
    }

    public SoundNodeType output(String name) {
        outputs.add(name);
        return this;
    }

    public SoundNodeType param(String name) {
        params.add(name);
        return this;
    }

    /** Adds a numeric setting, with the value it has when left out. */
    public SoundNodeType param(String name, double defaultValue) {
        paramDefaults.put(name, defaultValue);
        return param(name);
    }

    /** The default of a numeric setting, or null if the setting isn't a plain number. */
    public Double paramDefault(String name) {
        return paramDefaults.get(name);
    }

    /** Sets how many samples of delay memory a node with the given parameters uses, for the definition cost check. */
    public SoundNodeType memory(ToIntFunction<DataObject> memory) {
        this.memory = memory;
        return this;
    }

    public String id() {
        return id;
    }

    public List<String> inputs() {
        return inputs;
    }

    public float defaultValue(int input) {
        return defaults.get(input);
    }

    public List<String> outputs() {
        return outputs.isEmpty() ? DEFAULT_OUTPUTS : outputs;
    }

    public boolean hasParam(String name) {
        return params.contains(name);
    }

    /** The names of the settings this type reads that aren't ports. */
    public Set<String> params() {
        return Collections.unmodifiableSet(params);
    }

    public int gateInput() {
        return gateInput;
    }

    public int memory(DataObject params) {
        return memory.applyAsInt(params);
    }

    public SoundNode create(DataObject params, SoundRandom random) {
        return factory.create(params, random);
    }

    /** Creates the running state of a node. Throw a {@code DataException} for invalid parameters. */
    public interface Factory {

        SoundNode create(DataObject params, SoundRandom random);
    }
}
