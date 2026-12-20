package xyz.volcanobay.empiric.core.data.value;

import xyz.volcanobay.empiric.core.data.DataException;
import xyz.volcanobay.empiric.core.data.tree.DataNode;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * An ARGB color. A color without alpha is opaque.
 *
 * <p>In data it reads from {@code "#RRGGBB"}, {@code "#AARRGGBB"}, {@code "#RGB"}, {@code "0xAARRGGBB"} and
 * {@code "0xRRGGBB"}, a number, {@code [r, g, b]} and {@code [r, g, b, a]}, {@code {"r": 1, "g": 2, "b": 3, "a": 4}}
 * and a name. Channels written as whole numbers are 0 to 255, and if any channel has a decimal part they are all 0 to 1.
 * A number from 1 to 16777215 is an opaque RGB color, and any other number is a full ARGB int.
 *
 * <p>Names are the 16 basic CSS colors and {@code transparent}, then the Minecraft chat colors and the dye colors in
 * lowercase snake case. When a name is in several of these, the CSS color wins.
 */
public record Color(int argb) {

    public static final Color WHITE = new Color(0xFFFFFFFF);
    public static final Color BLACK = new Color(0xFF000000);
    public static final Color TRANSPARENT = new Color(0);

    private static final Map<String, Integer> NAMES = new HashMap<>();

    static {
        named(0x000000, "black");
        named(0xC0C0C0, "silver");
        named(0x808080, "gray", "grey");
        named(0xFFFFFF, "white");
        named(0x800000, "maroon");
        named(0xFF0000, "red");
        named(0x800080, "purple");
        named(0xFF00FF, "fuchsia");
        named(0x008000, "green");
        named(0x00FF00, "lime");
        named(0x808000, "olive");
        named(0xFFFF00, "yellow");
        named(0x000080, "navy");
        named(0x0000FF, "blue");
        named(0x008080, "teal");
        named(0x00FFFF, "aqua");
        NAMES.put("transparent", 0);
        named(0x0000AA, "dark_blue");
        named(0x00AA00, "dark_green");
        named(0x00AAAA, "dark_aqua");
        named(0xAA0000, "dark_red");
        named(0xAA00AA, "dark_purple");
        named(0xFFAA00, "gold");
        named(0x555555, "dark_gray");
        named(0xFF55FF, "light_purple");
        named(0xF9801D, "orange");
        named(0xC74EBD, "magenta");
        named(0x3AB3DA, "light_blue");
        named(0xF38BAA, "pink");
        named(0x9D9D97, "light_gray");
        named(0x169C9C, "cyan");
        named(0x835432, "brown");
    }

    public static Color rgb(int rgb) {
        return new Color(0xFF000000 | rgb);
    }

    public static Color of(int red, int green, int blue, int alpha) {
        return new Color((alpha & 0xFF) << 24 | (red & 0xFF) << 16 | (green & 0xFF) << 8 | blue & 0xFF);
    }

    public static Color of(int red, int green, int blue) {
        return of(red, green, blue, 255);
    }

    private static void named(int rgb, String... names) {
        for (String name : names) {
            NAMES.put(name, 0xFF000000 | rgb);
        }
    }

    public int rgb() {
        return argb & 0xFFFFFF;
    }

    public int alpha() {
        return argb >>> 24;
    }

    public int red() {
        return argb >> 16 & 0xFF;
    }

    public int green() {
        return argb >> 8 & 0xFF;
    }

    public int blue() {
        return argb & 0xFF;
    }

    public float alphaF() {
        return alpha() / 255f;
    }

    public float redF() {
        return red() / 255f;
    }

    public float greenF() {
        return green() / 255f;
    }

    public float blueF() {
        return blue() / 255f;
    }

    public Color withAlpha(int alpha) {
        return new Color((alpha & 0xFF) << 24 | rgb());
    }

    public String toHex() {
        if (alpha() == 255) {
            return String.format("#%06X", rgb());
        }
        return String.format("#%08X", argb);
    }

    public static Color parse(DataNode node) {
        switch (node.kind()) {
            case NUMBER -> {
                long number = node.asNumber().longValue();
                if (number > 0 && number <= 0xFFFFFF) {
                    return rgb((int) number);
                }
                return new Color((int) number);
            }
            case STRING -> {
                return parse(node.asString());
            }
            case ARRAY -> {
                List<DataNode> channels = node.elements();
                if (channels.size() != 3 && channels.size() != 4) {
                    throw new DataException("A color array needs 3 or 4 numbers but found " + node);
                }
                return fromChannels(channels.get(0), channels.get(1), channels.get(2), channels.size() == 4 ? channels.get(3) : null);
            }
            case OBJECT -> {
                if (node.get("r") == null && node.get("g") == null && node.get("b") == null) {
                    throw new DataException("A color object needs r, g and b but found " + node);
                }
                return fromChannels(node.get("r"), node.get("g"), node.get("b"), node.get("a"));
            }
            default -> throw new DataException("Expected a color but found " + node);
        }
    }

    public static Color parse(String text) {
        String clean = text.trim();
        if (clean.startsWith("#")) {
            return hex(clean.substring(1), text);
        }
        String lower = clean.toLowerCase(Locale.ROOT);
        if (lower.startsWith("0x")) {
            return hex(lower.substring(2), text);
        }
        Integer named = NAMES.get(lower.replace('-', '_').replace(' ', '_'));
        if (named == null) {
            throw new DataException("Unknown color \"" + text + "\", use #RRGGBB, #AARRGGBB, 0xAARRGGBB or a color name");
        }
        return new Color(named);
    }

    private static Color hex(String digits, String text) {
        try {
            long value = Long.parseLong(digits, 16);
            return switch (digits.length()) {
                case 3 -> of(((int) value >> 8 & 0xF) * 17, ((int) value >> 4 & 0xF) * 17, ((int) value & 0xF) * 17);
                case 6 -> rgb((int) value);
                case 8 -> new Color((int) value);
                default -> throw new DataException("A hex color needs 3, 6 or 8 digits but found \"" + text + "\"");
            };
        } catch (NumberFormatException e) {
            throw new DataException("Can't read the hex color \"" + text + "\"");
        }
    }

    private static Color fromChannels(DataNode red, DataNode green, DataNode blue, DataNode alpha) {
        DataNode[] nodes = {red, green, blue, alpha};
        boolean fraction = false;
        for (DataNode node : nodes) {
            if (node != null && !node.isNull()) {
                fraction |= !Values.isInteger(node);
            }
        }
        int[] values = new int[4];
        for (int i = 0; i < 4; i++) {
            DataNode node = nodes[i];
            if (node == null || node.isNull()) {
                values[i] = i == 3 ? 255 : 0;
            } else {
                values[i] = channel(node, fraction);
            }
        }
        return of(values[0], values[1], values[2], values[3]);
    }

    private static int channel(DataNode node, boolean fraction) {
        double value = node.asNumber().doubleValue();
        if (fraction) {
            if (value < 0 || value > 1) {
                throw new DataException("A color channel written as a fraction must be between 0 and 1 but was " + value);
            }
            return (int) Math.round(value * 255);
        }
        if (value < 0 || value > 255) {
            throw new DataException("A color channel must be between 0 and 255 but was " + value);
        }
        return (int) value;
    }

    DataNode toNode() {
        return DataNode.of(toHex());
    }
}
