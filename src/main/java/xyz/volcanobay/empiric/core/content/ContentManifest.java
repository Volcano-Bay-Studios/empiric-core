package xyz.volcanobay.empiric.core.content;

import xyz.volcanobay.empiric.core.data.tree.DataNode;

import java.util.*;
import java.util.function.Predicate;

/**
 * What a server's content sources (its mods and world datapacks) hold. That is the sources, every file with its
 * hash, and a summary of the things they add (such as {@code "Blocks" -> [mod:foo, mod:bar]}) for the join prompt.
 */
public record ContentManifest(List<Pack> packs, List<ContentFile> files, Map<String, List<String>> summary) {

    public static final ContentManifest EMPTY = new ContentManifest(List.of(), List.of(), Map.of());

    public ContentManifest {
        packs = List.copyOf(packs);
        files = List.copyOf(files);
        Map<String, List<String>> copy = new LinkedHashMap<>();
        summary.forEach((key, names) -> copy.put(key, List.copyOf(names)));
        summary = Collections.unmodifiableMap(copy);
    }

    /**
     * @param optional whether the package allows players to skip it. Only its asset files become optional.
     */
    public record Pack(String id, String name, String version, boolean optional) {
    }

    /**
     * This manifest without the sources {@code skip} accepts and their files, such as mods the player already has. The
     * summary is kept, since it only describes what the server adds.
     */
    public ContentManifest without(Predicate<Pack> skip) {
        Set<String> dropped = new HashSet<>();
        List<Pack> kept = new ArrayList<>();
        for (Pack pack : packs) {
            if (skip.test(pack)) {
                dropped.add(pack.id());
            } else {
                kept.add(pack);
            }
        }
        if (dropped.isEmpty()) {
            return this;
        }
        return new ContentManifest(kept, files.stream().filter(file -> !dropped.contains(file.pack())).toList(), summary);
    }

    public boolean isEmpty() {
        return files.isEmpty();
    }

    /**
     * A hash of every file's path and hash, which changes when any content changes.
     */
    public String hash() {
        return hashOf(files);
    }

    /**
     * A hash of the code files only, or an empty string when there are none.
     */
    public String codeHash() {
        List<ContentFile> code = files.stream().filter(file -> file.category() == ContentCategory.CODE).toList();
        return code.isEmpty() ? "" : hashOf(code);
    }

    private static String hashOf(List<ContentFile> files) {
        List<String> lines = new ArrayList<>();
        for (ContentFile file : files) {
            lines.add(file.pack() + "/" + file.path() + "=" + file.hash());
        }
        Collections.sort(lines);
        return ContentHash.of(String.join("\n", lines));
    }

    public boolean hasCode() {
        return files.stream().anyMatch(file -> file.category() == ContentCategory.CODE);
    }

    /**
     * Whether a player may join without any of it, which allows "Proceed without sync".
     */
    public boolean allOptional() {
        return !files.isEmpty() && files.stream().allMatch(ContentFile::optional);
    }

    public long totalSize() {
        return files.stream().mapToLong(ContentFile::size).sum();
    }

    /**
     * The files whose hash isn't in the cache yet, each hash once.
     */
    public List<ContentFile> missing(ContentCache cache) {
        Set<String> seen = new HashSet<>();
        List<ContentFile> missing = new ArrayList<>();
        for (ContentFile file : files) {
            if (seen.add(file.hash()) && !cache.has(file.hash())) {
                missing.add(file);
            }
        }
        return missing;
    }

    public ContentFile file(String hash) {
        for (ContentFile file : files) {
            if (file.hash().equals(hash)) {
                return file;
            }
        }
        return null;
    }

    /**
     * The files grouped by category, in category order.
     */
    public Map<ContentCategory, List<ContentFile>> byCategory() {
        Map<ContentCategory, List<ContentFile>> grouped = new EnumMap<>(ContentCategory.class);
        for (ContentFile file : files) {
            grouped.computeIfAbsent(file.category(), category -> new ArrayList<>()).add(file);
        }
        return grouped;
    }

    /**
     * Everything to list under "More info": the summary first, then each file category with its file names, where
     * code shows class names such as {@code Foo.class}.
     */
    public Map<String, List<String>> details() {
        Map<String, List<String>> details = new LinkedHashMap<>(summary);
        byCategory().forEach((category, list) -> {
            List<String> names = new ArrayList<>();
            for (ContentFile file : list) {
                String path = file.path();
                names.add(category == ContentCategory.CODE ? path.substring(path.lastIndexOf('/') + 1) : path);
            }
            details.merge(category.label(), names, (a, b) -> {
                List<String> merged = new ArrayList<>(a);
                merged.addAll(b);
                return merged;
            });
        });
        return details;
    }

    public DataNode toNode() {
        DataNode root = DataNode.object();
        DataNode packList = DataNode.array();
        for (Pack pack : packs) {
            DataNode node = DataNode.object();
            node.put("id", DataNode.of(pack.id()));
            node.put("name", DataNode.of(pack.name()));
            node.put("version", DataNode.of(pack.version()));
            node.put("optional", DataNode.of(pack.optional()));
            packList.add(node);
        }
        root.put("packs", packList);
        DataNode fileList = DataNode.array();
        for (ContentFile file : files) {
            DataNode node = DataNode.object();
            node.put("path", DataNode.of(file.path()));
            node.put("pack", DataNode.of(file.pack()));
            node.put("hash", DataNode.of(file.hash()));
            node.put("size", DataNode.of(file.size()));
            node.put("optional", DataNode.of(file.optional()));
            fileList.add(node);
        }
        root.put("files", fileList);
        DataNode summaryNode = DataNode.object();
        summary.forEach((key, names) -> {
            DataNode list = DataNode.array();
            names.forEach(name -> list.add(DataNode.of(name)));
            summaryNode.put(key, list);
        });
        root.put("summary", summaryNode);
        return root;
    }

    /**
     * Reads a manifest written by {@link #toNode()}. Categories are worked out again from the paths, and files whose
     * hash isn't valid are dropped, so a server can't steer the cache outside its folder.
     */
    public static ContentManifest fromNode(DataNode root) {
        List<Pack> packs = new ArrayList<>();
        for (DataNode node : root.get("packs").elements()) {
            packs.add(new Pack(node.get("id").asString(), node.get("name").asString(), node.get("version").asString(), node.get("optional").asBoolean()));
        }
        List<ContentFile> files = new ArrayList<>();
        for (DataNode node : root.get("files").elements()) {
            String path = node.get("path").asString();
            String hash = node.get("hash").asString();
            if (!ContentHash.isValid(hash)) {
                continue;
            }
            ContentCategory category = ContentCategory.of(path);
            boolean optional = node.get("optional").asBoolean() && category.canBeOptional();
            files.add(new ContentFile(path, node.get("pack").asString(), hash, node.get("size").asNumber().longValue(), category, optional));
        }
        Map<String, List<String>> summary = new LinkedHashMap<>();
        DataNode summaryNode = root.get("summary");
        if (summaryNode != null && summaryNode.isObject()) {
            summaryNode.entries().forEach((key, list) -> {
                List<String> names = new ArrayList<>();
                list.elementsOrSelf().forEach(name -> names.add(name.asString()));
                summary.put(key, names);
            });
        }
        return new ContentManifest(packs, files, summary);
    }
}
