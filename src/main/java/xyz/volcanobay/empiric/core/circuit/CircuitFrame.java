package xyz.volcanobay.empiric.core.circuit;

import xyz.volcanobay.empiric.core.data.Data;
import xyz.volcanobay.empiric.core.data.SelfSpec;

/**
 * A titled box drawn behind a graph's nodes. A frame with no nodes in it works as a comment.
 */
@SelfSpec
public class CircuitFrame {

    @Data
    public int id;
    @Data
    public float x;
    @Data
    public float y;
    @Data
    public float w;
    @Data
    public float h;
    @Data
    public String title = "";
    @Data
    public String color = "accent";

    public CircuitFrame() {
    }

    public CircuitFrame(int id, float x, float y, float w, float h, String title) {
        this.id = id;
        this.x = x;
        this.y = y;
        this.w = w;
        this.h = h;
        this.title = title;
    }

    public boolean holds(CircuitNode node) {
        return node.x >= x && node.x < x + w && node.y >= y && node.y < y + h;
    }
}
