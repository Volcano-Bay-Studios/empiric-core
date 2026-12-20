package xyz.volcanobay.empiric.core.module;

public record DropPolicy(String id) {

    public static final DropPolicy UNLOAD = new DropPolicy("unload");

    @Override
    public String toString() {
        return id;
    }
}
