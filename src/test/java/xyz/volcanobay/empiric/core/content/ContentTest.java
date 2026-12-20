package xyz.volcanobay.empiric.core.content;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import xyz.volcanobay.empiric.core.data.tree.DataNode;
import xyz.volcanobay.empiric.core.registry.SimpleRegistry;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class ContentTest {

    private static ContentFile file(String path, String text, boolean packOptional) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        ContentCategory category = ContentCategory.of(path);
        return new ContentFile(path, "pack", ContentHash.of(bytes), bytes.length, category, packOptional && category.canBeOptional());
    }

    private static ContentManifest manifest(ContentFile... files) {
        return new ContentManifest(List.of(new ContentManifest.Pack("pack", "Pack", "1", true)), List.of(files), Map.of("Blocks", List.of("mod:foo")));
    }

    @Test
    void categoriesFromPaths() {
        assertEquals(ContentCategory.DATA, ContentCategory.of("data/mod/prototypes/foo.json"));
        assertEquals(ContentCategory.MODELS, ContentCategory.of("assets/mod/models/block/foo.json"));
        assertEquals(ContentCategory.TEXTURES, ContentCategory.of("assets/mod/textures/block/foo.png"));
        assertEquals(ContentCategory.SOUNDS, ContentCategory.of("assets/mod/sounds/foo.ogg"));
        assertEquals(ContentCategory.CODE, ContentCategory.of("code/mod/Foo.class"));
        assertEquals(ContentCategory.OTHER, ContentCategory.of("assets/mod/lang/en_us.json"));
        assertFalse(ContentCategory.DATA.canBeOptional());
        assertFalse(ContentCategory.CODE.canBeOptional());
    }

    @Test
    void manifestRoundTripsAndHashes() {
        ContentManifest manifest = manifest(file("data/mod/prototypes/foo.json", "{}", true), file("code/mod/Foo.class", "cafe", true));
        ContentManifest read = ContentManifest.fromNode(manifest.toNode());
        assertEquals(manifest, read);
        assertEquals(manifest.hash(), read.hash());
        assertTrue(manifest.hasCode());
        assertFalse(manifest.allOptional(), "data and code are never optional");
        assertEquals(List.of("Foo.class"), manifest.details().get("Custom Code"));
        assertEquals(List.of("mod:foo"), manifest.details().get("Blocks"));
        ContentManifest changed = manifest(file("data/mod/prototypes/foo.json", "{\"a\":1}", true), file("code/mod/Foo.class", "cafe", true));
        assertNotEquals(manifest.hash(), changed.hash());
        assertEquals(manifest.codeHash(), changed.codeHash());
    }

    @Test
    void readingDropsBadHashesAndForcesRequired() {
        ContentManifest manifest = manifest(file("data/mod/prototypes/foo.json", "{}", true));
        DataNode node = manifest.toNode();
        node.get("files").elements().get(0).put("optional", DataNode.of(true));
        assertFalse(ContentManifest.fromNode(node).files().get(0).optional(), "a server can't mark data optional");
        node.get("files").elements().get(0).put("hash", DataNode.of("../../evil"));
        assertTrue(ContentManifest.fromNode(node).files().isEmpty());
    }

    @Test
    void assetsOnlyAreOptional() {
        ContentManifest assets = manifest(file("assets/mod/textures/a.png", "png", true), file("assets/mod/sounds/b.ogg", "ogg", true));
        assertTrue(assets.allOptional());
        ContentManifest required = manifest(file("assets/mod/textures/a.png", "png", false));
        assertFalse(required.allOptional(), "a package that isn't optional keeps its assets required");
    }

    @Test
    void cacheVerifiesDownloads(@TempDir Path dir) throws IOException {
        ContentCache cache = new ContentCache(dir);
        byte[] bytes = "hello world".getBytes(StandardCharsets.UTF_8);
        String hash = ContentHash.of(bytes);
        try (ContentCache.Download download = cache.begin(hash, bytes.length)) {
            download.append("hello ".getBytes(StandardCharsets.UTF_8));
            download.append("world".getBytes(StandardCharsets.UTF_8));
            download.finish();
        }
        assertTrue(cache.has(hash));
        assertArrayEquals(bytes, cache.read(hash));

        String other = ContentHash.of("other");
        try (ContentCache.Download download = cache.begin(other, 5)) {
            download.append("wrong".getBytes(StandardCharsets.UTF_8));
            assertThrows(IOException.class, download::finish);
        }
        assertFalse(cache.has(other), "a damaged file never lands in the cache");
        assertThrows(IllegalArgumentException.class, () -> cache.path("../x"));

        ContentManifest manifest = manifest(new ContentFile("assets/mod/a.txt", "pack", hash, bytes.length, ContentCategory.OTHER, true), new ContentFile("assets/mod/b.txt", "pack", other, 5, ContentCategory.OTHER, true));
        assertEquals(List.of(other), manifest.missing(cache).stream().map(ContentFile::hash).toList());
    }

    @Test
    void trustDecidesWhenToAsk() {
        ContentManifest manifest = manifest(file("data/mod/prototypes/foo.json", "{}", false), file("code/mod/Foo.class", "cafe", false));
        ContentTrust.Plan first = ContentTrust.plan(manifest, null);
        assertTrue(first.askContent() && first.askCode() && first.codeChanged());

        ContentTrust trusted = ContentTrust.decided(manifest, ContentTrust.Choice.TRUST, false, false);
        ContentTrust.Plan again = ContentTrust.plan(manifest, trusted);
        assertFalse(again.askContent() || again.askCode(), "the same content isn't asked about twice");
        assertEquals(ContentTrust.Choice.TRUST, again.choice());

        ContentManifest newData = manifest(file("data/mod/prototypes/foo.json", "{\"x\":1}", false), file("code/mod/Foo.class", "cafe", false));
        ContentTrust.Plan changed = ContentTrust.plan(newData, trusted);
        assertTrue(changed.askContent(), "changed content asks again without always");
        assertFalse(changed.askCode(), "the code itself didn't change");

        ContentTrust always = ContentTrust.decided(manifest, ContentTrust.Choice.TRUST, true, true);
        ContentManifest newCode = manifest(file("data/mod/prototypes/foo.json", "{}", false), file("code/mod/Foo.class", "beef", false));
        ContentTrust.Plan auto = ContentTrust.plan(newCode, always);
        assertFalse(auto.askContent() || auto.askCode(), "always downloads changes without asking");
        assertTrue(auto.codeChanged(), "the download still says it is updating code");

        ContentTrust skipped = new ContentTrust(manifest.hash(), "", ContentTrust.Choice.SKIP, true, false);
        assertTrue(ContentTrust.plan(manifest, skipped).askContent(), "a skip can't be reused once something is required");
    }

    @Test
    void sessionLayerComesAndGoes() {
        SimpleRegistry<String> registry = new SimpleRegistry<>();
        registry.register("base:a", "A");
        registry.freeze();
        assertThrows(IllegalStateException.class, () -> registry.registerSession("x:b", "B"));
        registry.openSession();
        registry.registerSession("x:b", "B");
        assertEquals("B", registry.get("x:b"));
        assertEquals(1, registry.indexOf("B"));
        assertTrue(registry.isSessionEntry("x:b"));
        assertFalse(registry.isSessionEntry("base:a"));
        assertThrows(IllegalStateException.class, () -> registry.register("x:c", "C"), "the frozen part stays frozen");
        registry.closeSession();
        assertNull(registry.get("x:b"));
        assertEquals(1, registry.size());
        assertEquals(-1, registry.indexOf("B"));
        registry.openSession();
        registry.registerSession("y:b", "B2");
        registry.openSession();
        assertNull(registry.get("y:b"), "opening a new session drops the old one");
    }
}
