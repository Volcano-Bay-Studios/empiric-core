package xyz.volcanobay.empiric.core.ui;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.ui.widget.Completion;
import xyz.volcanobay.empiric.core.ui.widget.TextArea;
import xyz.volcanobay.empiric.core.ui.widget.TextField;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompletionTest {

    @Test
    void ranksInOrder() {
        int exact = Completion.rank("stone", "STONE");
        int prefix = Completion.rank("stone_bricks", "stone");
        int path = Completion.rank("minecraft:stone", "stone");
        int substring = Completion.rank("cobblestone", "stone");
        int fuzzy = Completion.rank("smooth_tone", "stne");
        assertTrue(exact < prefix);
        assertTrue(prefix < path);
        assertTrue(path < substring);
        assertTrue(substring < fuzzy);
        assertEquals(-1, Completion.rank("dirt", "stone"));
        assertEquals(Completion.rank("a", ""), Completion.rank("b", ""));
    }

    @Test
    void ofSortsAndCaps() {
        Completion.Completer completer = Completion.of(() -> List.of("cobblestone", "minecraft:stone", "stone_bricks", "stone", "dirt"));
        List<String> labels = new ArrayList<>();
        for (Completion.Suggestion suggestion : completer.complete("stone", 5)) {
            labels.add(suggestion.label());
        }
        assertEquals(List.of("stone", "stone_bricks", "minecraft:stone", "cobblestone"), labels);

        List<String> many = new ArrayList<>();
        for (int i = 0; i < 500; i++) {
            many.add("item" + i);
        }
        assertEquals(200, Completion.of(() -> many).complete("", 0).size());
    }

    @Test
    void ofIgnoresLeadingHash() {
        Completion.Completer completer = Completion.of(() -> List.of("minecraft:logs", "minecraft:stone"));
        List<Completion.Suggestion> found = completer.complete("#minecraft:lo", 13);
        assertEquals(1, found.size());
        assertEquals("minecraft:logs", found.getFirst().insert());
    }

    @Test
    void findsTokenStart() {
        assertEquals(0, Completion.tokenStart("#minecraft:lo", 13));
        String text = "[\"a\", \"minecraft:st";
        assertEquals(text.indexOf("minecraft"), Completion.tokenStart(text, text.length()));
        assertEquals(2, Completion.tokenStart("[\"a", 2));
        assertEquals(3, Completion.tokenStart("a, ", 3));
        assertEquals(0, Completion.tokenStart("abc", 99));
    }

    private static TextField fieldIn(UiRoot[] holder) {
        TextField field = new TextField();
        field.completer(Completion.of(() -> List.of("minecraft:stone", "minecraft:dirt", "minecraft:stick")));
        UiRoot root = new UiRoot(field, null, HeadlessHost.INSTANCE);
        root.resize(400, 300);
        root.tick();
        holder[0] = root;
        return field;
    }

    private static void type(UiRoot root, String text) {
        for (int i = 0; i < text.length(); i++) {
            root.character(text.charAt(i), 0);
        }
    }

    @Test
    void typingOpensPopupAndTabAccepts() {
        UiRoot[] holder = new UiRoot[1];
        TextField field = fieldIn(holder);
        UiRoot root = holder[0];
        root.focus(field);
        type(root, "st");
        assertEquals(1, root.popups().size());
        root.key(Keys.DOWN, 0);
        assertTrue(root.key(Keys.TAB, 0));
        assertEquals("minecraft:stone", field.text());
        assertTrue(root.popups().isEmpty());
        assertEquals(field.text().length(), field.cursor());
    }

    @Test
    void enterAcceptsWithoutSubmitAndEscapeCloses() {
        UiRoot[] holder = new UiRoot[1];
        TextField field = fieldIn(holder);
        UiRoot root = holder[0];
        List<String> submitted = new ArrayList<>();
        field.onSubmit(submitted::add);
        root.focus(field);
        type(root, "dir");
        assertEquals(1, root.popups().size());
        root.key(Keys.ENTER, 0);
        assertEquals("minecraft:dirt", field.text());
        assertTrue(submitted.isEmpty());
        assertTrue(root.popups().isEmpty());

        field.setText("");
        type(root, "sto");
        assertEquals(1, root.popups().size());
        assertTrue(root.key(Keys.ESCAPE, 0));
        assertTrue(root.popups().isEmpty());
        assertEquals(root.focused(), field);
    }

    @Test
    void losingFocusClosesPopup() {
        UiRoot[] holder = new UiRoot[1];
        TextField field = fieldIn(holder);
        UiRoot root = holder[0];
        root.focus(field);
        type(root, "st");
        assertFalse(root.popups().isEmpty());
        root.focus(null);
        assertTrue(root.popups().isEmpty());
    }

    private static TextArea areaIn(UiRoot[] holder) {
        TextArea area = new TextArea();
        area.completer(Completion.of(() -> List.of("minecraft:stone", "minecraft:dirt", "minecraft:stick")));
        UiRoot root = new UiRoot(area, null, HeadlessHost.INSTANCE);
        root.resize(400, 300);
        root.tick();
        holder[0] = root;
        return area;
    }

    @Test
    void areaEnterAcceptsWithoutNewline() {
        UiRoot[] holder = new UiRoot[1];
        TextArea area = areaIn(holder);
        UiRoot root = holder[0];
        root.focus(area);
        type(root, "x");
        root.key(Keys.ENTER, 0);
        type(root, "\"dir");
        assertEquals(1, root.popups().size());
        assertTrue(root.key(Keys.ENTER, 0));
        assertEquals("x\n\"minecraft:dirt", area.text());
        assertEquals(2, area.lineCount());
        assertTrue(root.popups().isEmpty());
    }

    @Test
    void areaArrowsMoveHighlightAndEscapeCloses() {
        UiRoot[] holder = new UiRoot[1];
        TextArea area = areaIn(holder);
        UiRoot root = holder[0];
        root.focus(area);
        type(root, "st");
        assertEquals(1, root.popups().size());
        root.key(Keys.DOWN, 0);
        root.key(Keys.TAB, 0);
        assertEquals("minecraft:stone", area.text());
        area.setText("");
        type(root, "sto");
        assertEquals(1, root.popups().size());
        assertTrue(root.key(Keys.ESCAPE, 0));
        assertTrue(root.popups().isEmpty());
        assertEquals(root.focused(), area);
    }

    @Test
    void areaCaretMoveAndFocusLossClosePopup() {
        UiRoot[] holder = new UiRoot[1];
        TextArea area = areaIn(holder);
        UiRoot root = holder[0];
        root.focus(area);
        type(root, "st");
        root.key(Keys.LEFT, 0);
        assertTrue(root.popups().isEmpty());
        type(root, "i");
        assertFalse(root.popups().isEmpty());
        root.focus(null);
        assertTrue(root.popups().isEmpty());
    }

    @Test
    void ctrlSpaceOpensOnEmptyToken() {
        UiRoot[] holder = new UiRoot[1];
        TextArea area = areaIn(holder);
        UiRoot root = holder[0];
        root.focus(area);
        assertTrue(root.popups().isEmpty());
        root.key(Keys.SPACE, Keys.CONTROL);
        assertEquals(1, root.popups().size());
    }

    @Test
    void matchRanksAndMaps() {
        List<Completion.Suggestion> found = Completion.match("stone", List.of("cobblestone", "stone", "dirt"), value -> value, value -> new Completion.Suggestion(value, value, "d", null));
        assertEquals(2, found.size());
        assertEquals("stone", found.getFirst().label());
    }
}
