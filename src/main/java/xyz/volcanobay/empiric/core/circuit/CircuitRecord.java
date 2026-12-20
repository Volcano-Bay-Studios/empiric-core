package xyz.volcanobay.empiric.core.circuit;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A message with named fields, such as a packet a mod defines. The type id names what the fields mean. Circuits only
 * pass records along and read their fields; what a record means is up to the nodes that make and read it.
 */
public record CircuitRecord(String type, Map<String, Object> fields) {

    public CircuitRecord {
        fields = Collections.unmodifiableMap(new LinkedHashMap<>(fields));
    }

    public Object get(String field) {
        return fields.get(field);
    }

    /**
     * A copy with one field changed.
     */
    public CircuitRecord with(String field, Object value) {
        Map<String, Object> changed = new LinkedHashMap<>(fields);
        changed.put(field, value);
        return new CircuitRecord(type, changed);
    }
}
