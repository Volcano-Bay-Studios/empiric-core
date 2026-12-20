package xyz.volcanobay.empiric.core.registry;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.registry.fixtures.afterbad.Orphan;
import xyz.volcanobay.empiric.core.registry.fixtures.aftercross.Mine;
import xyz.volcanobay.empiric.core.registry.fixtures.afterok.Early;
import xyz.volcanobay.empiric.core.registry.fixtures.callbacks.Dyn;
import xyz.volcanobay.empiric.core.registry.fixtures.createreg.Merlin;
import xyz.volcanobay.empiric.core.registry.fixtures.createreg.WizardRegistry;
import xyz.volcanobay.empiric.core.registry.fixtures.crossmod.Gadget;
import xyz.volcanobay.empiric.core.registry.fixtures.cycle.A;
import xyz.volcanobay.empiric.core.registry.fixtures.cyclebroken.B;
import xyz.volcanobay.empiric.core.registry.fixtures.declared.Ordered;
import xyz.volcanobay.empiric.core.registry.fixtures.dupes.One;
import xyz.volcanobay.empiric.core.registry.fixtures.factory.Holder;
import xyz.volcanobay.empiric.core.registry.fixtures.factory.Labeled;
import xyz.volcanobay.empiric.core.registry.fixtures.latereg.Late;
import xyz.volcanobay.empiric.core.registry.fixtures.meta.Fire;
import xyz.volcanobay.empiric.core.registry.fixtures.namespaces.Plain;
import xyz.volcanobay.empiric.core.registry.fixtures.nspkg.InPackage;
import xyz.volcanobay.empiric.core.registry.fixtures.order.Chain;
import xyz.volcanobay.empiric.core.registry.fixtures.rankslazy.Two;
import xyz.volcanobay.empiric.core.registry.fixtures.reffill.Solo;
import xyz.volcanobay.empiric.core.registry.fixtures.unrelated.Bystander;
import xyz.volcanobay.empiric.core.registry.fixtures.variants.Colored;
import xyz.volcanobay.empiric.core.registry.support.*;

import java.lang.annotation.Annotation;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

class RegistrationTest {

    private static final Predicate<RegistrationAdapter<?>> ALL = adapter -> true;

    @AfterEach
    void resetRefs() {
        TestRefs.reset();
    }

    private static TestAdapter<Thing> things() {
        return new TestAdapter<>("test:things", Thing.class);
    }

    private static RegistrationPlatform ranked() {
        return new RegistrationPlatform() {
            @Override
            public int rank(String registry) {
                return switch (registry) {
                    case "test:r1" -> 0;
                    case "test:r2" -> 1;
                    default -> -1;
                };
            }

            @Override
            public ClassLoader loader(String className) {
                return getClass().getClassLoader();
            }
        };
    }

    @Test
    void namespacesComeFromScanClassAndPackage() throws Exception {
        TestAdapter<Thing> adapter = things();
        Scans.system(Plain.class, "def", adapter).run(ALL);
        assertEquals(List.of("own:own", "def:plain"), List.copyOf(adapter.registered.keySet()));
        TestAdapter<Thing> packaged = things();
        Scans.system(InPackage.class, "def", packaged).run(ALL);
        assertEquals(List.of("pkg:inpackage", "cls:over"), List.copyOf(packaged.registered.keySet()));
    }

    @Test
    void missingNamespaceFails() throws Exception {
        RegistrySystem system = Scans.system(Plain.class, null, things());
        IllegalStateException error = assertThrows(IllegalStateException.class, () -> system.run(ALL));
        assertTrue(error.getMessage().contains("has no namespace"), error.getMessage());
    }

    @Test
    void dependenciesRegisterFirst() throws Exception {
        TestAdapter<Thing> adapter = things();
        Scans.system(Chain.class, "def", adapter).run(ALL);
        assertEquals(List.of("def:zz", "def:aa"), List.copyOf(adapter.registered.keySet()));
        Chain.Left left = (Chain.Left) adapter.registered.get("def:aa");
        assertSame(adapter.registered.get("def:zz"), left.right);
    }

    @Test
    void plainDependencyAgainstFixedRanksFails() throws Exception {
        RegistrySystem system = Scans.system(fixtureAnchor("ranksplain"), "def", new TestAdapter<>("test:r1", R1Thing.class), new TestAdapter<>("test:r2", R2Thing.class));
        system.platform(ranked());
        IllegalStateException error = assertThrows(IllegalStateException.class, () -> system.run(ALL));
        assertTrue(error.getMessage().contains("Ref<T>"), error.getMessage());
    }

    @Test
    void plainDependencyWorksWithoutRanks() throws Exception {
        TestAdapter<R1Thing> one = new TestAdapter<>("test:r1", R1Thing.class);
        TestAdapter<R2Thing> two = new TestAdapter<>("test:r2", R2Thing.class);
        Scans.system(fixtureAnchor("ranksplain"), "def", one, two).run(ALL);
        assertEquals(1, one.registered.size());
        assertEquals(1, two.registered.size());
    }

    @Test
    void refDependencyAgainstFixedRanksWorks() throws Exception {
        RegistrySystem system = Scans.system(Two.class, "def", new TestAdapter<>("test:r1", R1Thing.class), new TestAdapter<>("test:r2", R2Thing.class));
        system.platform(ranked());
        system.run(ALL);
        assertTrue(Two.SELF.isBound());
        assertEquals("def:two", Two.SELF.id());
    }

    @Test
    void cyclesFail() throws Exception {
        RegistrySystem system = Scans.system(A.class, "def", things());
        IllegalStateException error = assertThrows(IllegalStateException.class, () -> system.run(ALL));
        assertTrue(error.getMessage().contains("cycle"), error.getMessage());
        assertTrue(error.getMessage().contains("def:a -> def:b -> def:a"), error.getMessage());
    }

    @Test
    void refBreaksCycles() throws Exception {
        TestAdapter<Thing> adapter = things();
        Scans.system(B.class, "def", adapter).run(ALL);
        assertEquals(2, adapter.registered.size());
    }

    @Test
    void variantsFillTheirRefsAndHooks() throws Exception {
        Map<String, String> tags = new LinkedHashMap<>();
        TestAdapter<Thing> adapter = new TestAdapter<>("test:things", Thing.class) {
            @Override
            public Thing create(RegistrationEntry entry) {
                Thing thing = super.create(entry);
                tags.put(entry.id(), entry.hook(Hook.class, String.class));
                return thing;
            }

            @Override
            public List<Class<? extends Annotation>> hookAnnotations() {
                return List.of(Hook.class);
            }
        };
        Scans.system(Colored.class, "def", adapter).run(ALL);
        assertSame(adapter.registered.get("def:red"), Colored.RED.get());
        assertSame(adapter.registered.get("def:blue"), Colored.BLUE.get());
        assertEquals(Map.of("def:red", "tag-red", "def:blue", "tag-blue"), tags);
    }

    @Test
    void metaAnnotationRoutesToItsRegistry() throws Exception {
        TestAdapter<SpellBase> adapter = new TestAdapter<>("test:spells", SpellBase.class);
        Scans.system(Fire.class, "def", adapter).run(ALL);
        assertInstanceOf(Fire.class, adapter.registered.get("def:fire"));
    }

    @Test
    void createdRegistryReceivesEntries() throws Exception {
        Scans.system(Merlin.class, "def").run(ALL);
        assertEquals(1, WizardRegistry.WIZARDS.get().size());
        assertInstanceOf(Merlin.class, WizardRegistry.WIZARDS.get().get("def:merlin"));
    }

    @Test
    void classEntryFillsItsRefs() throws Exception {
        TestAdapter<Thing> adapter = things();
        Scans.system(Solo.class, "def", adapter).run(ALL);
        assertSame(adapter.registered.get("def:solo"), Solo.SELF.get());
        assertSame(adapter.registered.get("def:solo"), Solo.AS_THING.get());
        assertEquals("def:solo", Solo.SELF.id());
    }

    @Test
    void refFactoryBuildsEachFieldAndCanReadEarlierRefs() throws Exception {
        TestAdapter<Thing> adapter = things();
        Scans.system(Holder.class, "def", adapter).run(ALL);
        assertEquals("one", Holder.A.get().label);
        assertEquals("two", Holder.B.get().label);
        assertSame(adapter.registered.get("def:a"), Holder.A.get());
        assertSame(adapter.registered.get("def:b"), Holder.B.get());
        assertEquals("one-three", ((Labeled) adapter.registered.get("def:c")).label);
        assertSame(Holder.C.get(), adapter.registered.get("def:c"));
    }

    @Test
    void entriesRegisterInDeclarationOrder() throws Exception {
        TestAdapter<Thing> adapter = things();
        Scans.system(Ordered.class, "def", adapter).run(ALL);
        assertEquals(List.of("def:zeta", "def:alpha", "def:mid"), List.copyOf(adapter.registered.keySet()));
    }

    @Test
    void callbackRegistersEntries() throws Exception {
        TestAdapter<Thing> adapter = things();
        Scans.system(Dyn.class, "def", adapter).run(ALL);
        assertEquals(List.of("def:dyn0", "def:dyn1", "def:dyn2"), List.copyOf(adapter.registered.keySet()));
    }

    @Test
    void duplicateIdsFail() throws Exception {
        RegistrySystem system = Scans.system(One.class, "def", things());
        IllegalStateException error = assertThrows(IllegalStateException.class, () -> system.run(ALL));
        assertTrue(error.getMessage().contains("duplicate"), error.getMessage());
    }

    @Test
    void entriesAreListed() throws Exception {
        RegistrySystem system = Scans.system(Chain.class, "def", things());
        system.run(ALL);
        assertEquals(2, system.entries().size());
        system.run(ALL);
        assertEquals(2, system.entries().size());
    }

    @Test
    void metaAnnotationIsFoundThroughTheClassLoaderLookup() throws Exception {
        ClassScanner scanner = new ClassScanner();
        scanner.scan(Gadget.class.getResourceAsStream("Gadget.class"), "def");
        TestAdapter<Thing> adapter = new TestAdapter<>("test:widgets", Thing.class);
        RegistrySystem system = new RegistrySystem();
        system.bindAdapter(adapter);
        system.addScan(scanner.result());
        system.run(ALL);
        assertInstanceOf(Gadget.class, adapter.registered.get("def:gadget"));
    }

    @Test
    void adapterForSuppliesRegistriesCreatedLater() throws Exception {
        TestAdapter<Thing> late = new TestAdapter<>("test:late", Thing.class);
        boolean[] exists = {false};
        RegistrySystem system = new RegistrySystem();
        system.platform(new RegistrationPlatform() {
            @Override
            public int rank(String registry) {
                return -1;
            }

            @Override
            public ClassLoader loader(String className) {
                return getClass().getClassLoader();
            }

            @Override
            public RegistrationAdapter<?> adapterFor(String registryId) {
                return exists[0] && registryId.equals("test:late") ? late : null;
            }
        });
        system.addScan(Scans.scan(Late.class, "def"));
        system.run(ALL);
        assertEquals(java.util.Set.of("test:late"), system.unresolvedRegistries());
        assertThrows(IllegalStateException.class, system::requireResolved);
        exists[0] = true;
        system.resolvePending();
        system.run(ALL);
        system.requireResolved();
        assertInstanceOf(Late.class, late.registered.get("def:late"));
    }

    @Test
    void methodsWithUnrelatedAnnotationsAreIgnored() throws Exception {
        TestAdapter<Thing> adapter = things();
        Scans.system(Bystander.class, "def", adapter).run(ALL);
        assertEquals(List.of("def:bystander"), List.copyOf(adapter.registered.keySet()));
    }

    @Test
    void afterOrdersEntriesOfTheSameRegistry() throws Exception {
        TestAdapter<Thing> adapter = things();
        Scans.system(Early.class, "def", adapter).run(ALL);
        assertEquals(List.of("def:late", "def:early"), List.copyOf(adapter.registered.keySet()));
    }

    @Test
    void afterWithAnUnknownIdFails() throws Exception {
        RegistrySystem system = Scans.system(Orphan.class, "def", things());
        IllegalStateException error = assertThrows(IllegalStateException.class, () -> system.run(ALL));
        assertTrue(error.getMessage().contains("def:nowhere"), error.getMessage());
    }

    @Test
    void afterFallsBackToOtherRegistries() throws Exception {
        RegistrySystem system = Scans.system(Mine.class, "def", new TestAdapter<>("test:r1", R1Thing.class), new TestAdapter<>("test:r2", R2Thing.class));
        system.run(ALL);
    }

    @Test
    void failedPreparationKeepsTheEntriesForARetry() throws Exception {
        RegistrySystem system = new RegistrySystem();
        system.addScan(Scans.scan(Chain.class, "def"));
        assertThrows(IllegalStateException.class, () -> system.run(ALL));
        TestAdapter<Thing> adapter = things();
        system.bindAdapter(adapter);
        system.run(ALL);
        assertEquals(2, adapter.registered.size());
    }

    @Test
    void scanningTheSameAnchorTwiceRegistersOnce() throws Exception {
        TestAdapter<Thing> adapter = things();
        RegistrySystem system = Scans.system(Chain.class, "def", adapter);
        system.addScan(Scans.scan(Chain.class, "def"));
        system.run(ALL);
        assertEquals(2, adapter.registered.size());
    }

    private static Class<?> fixtureAnchor(String name) throws Exception {
        return Class.forName("xyz.volcanobay.empiric.core.registry.fixtures." + name + ".One", false, RegistrationTest.class.getClassLoader());
    }
}
