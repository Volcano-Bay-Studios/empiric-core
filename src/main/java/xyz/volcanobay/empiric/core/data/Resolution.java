package xyz.volcanobay.empiric.core.data;

import java.util.List;

public record Resolution(Mode mode, List<String> names) {

    public static final Resolution DEFAULT = new Resolution(Mode.INHERIT, List.of());

    public Resolution child(Mode resolved) {
        if (resolved == Mode.UPDATE) {
            return new Resolution(Mode.UPDATE, List.of());
        }
        return DEFAULT;
    }

    public Resolution withMode(Mode mode) {
        return new Resolution(mode, names);
    }

    public Resolution withNames(String[] names) {
        return new Resolution(mode, List.of(names));
    }
}
