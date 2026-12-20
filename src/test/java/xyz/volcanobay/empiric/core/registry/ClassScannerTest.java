package xyz.volcanobay.empiric.core.registry;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.registry.ScanResult.ScannedElement;
import xyz.volcanobay.empiric.core.registry.fixtures.loading.Lazy;
import xyz.volcanobay.empiric.core.registry.support.LoadFlag;
import xyz.volcanobay.empiric.core.registry.support.Scans;
import xyz.volcanobay.empiric.core.registry.support.Thing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class ClassScannerTest {

    @Test
    void scanningDoesNotInitializeClasses() throws Exception {
        ScanResult result = Scans.scan(Lazy.class, "def");
        Class.forName(Lazy.class.getName(), false, getClass().getClassLoader());
        assertFalse(LoadFlag.loaded);
        assertEquals(1, result.classes().size());
        ScannedElement classElement = null;
        ScannedElement fieldElement = null;
        ScannedElement methodElement = null;
        for (ScannedElement element : result.elements()) {
            switch (element.kind()) {
                case CLASS -> classElement = element;
                case FIELD -> fieldElement = element;
                case METHOD -> methodElement = element;
            }
        }
        assertEquals("lazy", classElement.values().get("value"));
        assertEquals(Lazy.class.getName(), classElement.className());
        assertEquals("FIELD", fieldElement.member());
        assertEquals("field", fieldElement.values().get("value"));
        assertEquals("make", methodElement.member());
        assertEquals("()L" + Thing.class.getName().replace('.', '/') + ";", methodElement.descriptor());
        assertEquals("def", methodElement.namespace());
        assertEquals(3, result.resolve().size());
    }
}
