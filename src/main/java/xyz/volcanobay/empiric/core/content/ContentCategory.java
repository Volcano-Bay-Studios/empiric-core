package xyz.volcanobay.empiric.core.content;

/**
 * What kind of file a content source holds, judged from its path. Only assets can be optional. Data and code have to
 * match between server and client, so a player can never skip them.
 */
public enum ContentCategory {
    DATA("Data", false),
    MODELS("Models", true),
    TEXTURES("Textures", true),
    SOUNDS("Sounds", true),
    CODE("Custom Code", false),
    OTHER("Other", true);

    private final String label;
    private final boolean canBeOptional;

    ContentCategory(String label, boolean canBeOptional) {
        this.label = label;
        this.canBeOptional = canBeOptional;
    }

    public String label() {
        return label;
    }

    public boolean canBeOptional() {
        return canBeOptional;
    }

    /**
     * The category of a file from its path inside a package, such as {@code data/mod/prototypes/foo.json} or
     * {@code assets/mod/textures/block/foo.png}.
     */
    public static ContentCategory of(String path) {
        if (path.startsWith("data/")) {
            return DATA;
        }
        if (path.startsWith("code/")) {
            return CODE;
        }
        if (path.startsWith("assets/")) {
            String[] parts = path.split("/");
            String folder = parts.length > 2 ? parts[2] : "";
            if (folder.equals("models") || folder.equals("blockstates")) {
                return MODELS;
            }
            if (folder.equals("textures")) {
                return TEXTURES;
            }
            if (folder.equals("sounds") || folder.equals("sounds.json")) {
                return SOUNDS;
            }
        }
        return OTHER;
    }
}
