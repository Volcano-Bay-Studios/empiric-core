package xyz.volcanobay.empiric.core.module;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.EmpiricEngine;
import xyz.volcanobay.empiric.core.EmpiricEngineTest.TestAttachment;
import xyz.volcanobay.empiric.core.EmpiricEngineTest.TestAttachmentType;
import xyz.volcanobay.empiric.core.attachment.ModuleAttachment;
import xyz.volcanobay.empiric.core.data.ByteArrayDataBuffer;
import xyz.volcanobay.empiric.core.data.DataBuffer;
import xyz.volcanobay.empiric.core.data.DataContext;
import xyz.volcanobay.empiric.core.data.Encoding;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

public class DependencyTest {

    private static final List<String> LOG = new ArrayList<>();

    public static class Base extends Module<TestAttachment> {

        @Override
        protected void onAttach() {
            LOG.add(getClass().getSimpleName());
        }
    }

    public static final class B extends Base {
    }

    public static final class C extends Base {
    }

    public static final class A extends Base {

        @Requires
        private B b;
        B seenOnAttach;
        B seenOnLoad;

        @Override
        protected void onAttach() {
            seenOnAttach = b;
            super.onAttach();
        }

        @Override
        protected void onLoad() {
            seenOnLoad = b;
        }

        B b() {
            return b;
        }
    }

    public static final class ChainB extends Base {

        @Requires
        C c;
    }

    public static final class ChainA extends Base {

        @Requires
        ChainB b;
    }

    public static final class CycleA extends Base {

        @Requires
        CycleB b;
    }

    public static final class CycleB extends Base {

        @Requires
        CycleA a;
    }

    public static final class Machine extends Base {
    }

    public static final class OtherMachine extends Base {
    }

    public static final class Child extends Module<ModuleAttachment> {

        @Parent
        Machine machine;
        Machine seenOnAttach;

        @Override
        protected void onAttach() {
            seenOnAttach = machine;
        }
    }

    public static final class AnyParentChild extends Module<ModuleAttachment> {

        @Parent
        Module<?> parent;
    }

    public static final class Orphan extends Base {

        @Parent
        Machine machine;
    }

    public static final class Sibling extends Module<ModuleAttachment> {
    }

    public static final class Both extends Module<ModuleAttachment> {

        @Requires
        Sibling sibling;
        @Parent
        Machine machine;
    }

    public static class Parentless extends Base {

        @Requires
        private B b;

        B superB() {
            return b;
        }
    }

    public static final class Inheriting extends Parentless {

        @Requires
        private C c;

        C ownC() {
            return c;
        }
    }

    public static final class Exploding extends Base {

        @Override
        protected void onAttach() {
            throw new IllegalArgumentException("broken");
        }
    }

    private EmpiricEngine engine;
    private ModuleSystem system;
    private TestAttachmentType attachmentType;

    @BeforeEach
    void setUp() {
        LOG.clear();
        engine = new EmpiricEngine();
        system = engine.modules();
        attachmentType = system.registerAttachment(new TestAttachmentType());
    }

    private <M extends Module<TestAttachment>> ModuleType<M, TestAttachment> register(String id, Class<M> moduleClass, java.util.function.Supplier<M> factory) {
        ModuleType<M, TestAttachment> type = ModuleType.builder(() -> id, moduleClass, attachmentType, factory).build();
        return system.register(type);
    }

    private TestAttachment holder() {
        return new TestAttachment(attachmentType);
    }

    @Test
    void attachingAttachesRequiredFirst() {
        ModuleType<A, TestAttachment> a = register("test:a", A.class, A::new);
        ModuleType<B, TestAttachment> b = register("test:b", B.class, B::new);
        system.subscribe("test", a);
        TestAttachment holder = holder();
        A module = a.attach(holder);
        assertEquals(List.of("B", "A"), LOG);
        assertSame(b.get(holder), module.b());
        assertSame(module.b(), module.seenOnAttach);
    }

    @Test
    void existingRequiredIsReused() {
        ModuleType<A, TestAttachment> a = register("test:a", A.class, A::new);
        ModuleType<B, TestAttachment> b = register("test:b", B.class, B::new);
        system.subscribe("test", a);
        TestAttachment holder = holder();
        B existing = b.attach(holder);
        assertSame(existing, a.attach(holder).b());
        assertEquals(List.of("B", "A"), LOG);
    }

    @Test
    void detachingRequiredDetachesDependentFirst() {
        ModuleType<A, TestAttachment> a = register("test:a", A.class, A::new);
        ModuleType<B, TestAttachment> b = register("test:b", B.class, B::new);
        system.subscribe("test", a);
        TestAttachment holder = holder();
        A module = a.attach(holder);
        assertTrue(b.detach(holder));
        assertNull(a.get(holder));
        assertNull(b.get(holder));
        assertFalse(module.isAttached());
        assertNull(module.b());
    }

    @Test
    void detachingDependentLeavesRequired() {
        ModuleType<A, TestAttachment> a = register("test:a", A.class, A::new);
        ModuleType<B, TestAttachment> b = register("test:b", B.class, B::new);
        system.subscribe("test", a);
        TestAttachment holder = holder();
        A module = a.attach(holder);
        assertTrue(a.detach(holder));
        assertNotNull(b.get(holder));
        assertNull(module.b());
    }

    @Test
    void subscribingEnablesRequired() {
        ModuleType<A, TestAttachment> a = register("test:a", A.class, A::new);
        ModuleType<B, TestAttachment> b = register("test:b", B.class, B::new);
        assertFalse(b.isEnabled());
        system.subscribe("test", a);
        assertTrue(b.isEnabled());
        assertEquals(1, a.requires().size());
        system.unsubscribe("test", a);
        assertFalse(b.isEnabled());
    }

    @Test
    void requiredTypeMayRegisterAfterTheDependent() {
        ModuleType<A, TestAttachment> a = register("test:a", A.class, A::new);
        ModuleType<B, TestAttachment> b = register("test:b", B.class, B::new);
        assertEquals(List.of(b), a.requires());
    }

    @Test
    void unregisteredRequiredErrors() {
        ModuleType<A, TestAttachment> a = register("test:a", A.class, A::new);
        IllegalStateException error = assertThrows(IllegalStateException.class, () -> system.subscribe("test", a));
        assertTrue(error.getMessage().contains("isn't registered as a module type"));
    }

    @Test
    void chainAttachesDeepestFirst() {
        ModuleType<ChainA, TestAttachment> a = register("test:a", ChainA.class, ChainA::new);
        ModuleType<ChainB, TestAttachment> b = register("test:b", ChainB.class, ChainB::new);
        ModuleType<C, TestAttachment> c = register("test:c", C.class, C::new);
        system.subscribe("test", a);
        assertTrue(c.isEnabled());
        TestAttachment holder = holder();
        a.attach(holder);
        assertEquals(List.of("C", "ChainB", "ChainA"), LOG);
        c.detach(holder);
        assertNull(b.get(holder));
        assertNull(a.get(holder));
    }

    @Test
    void cycleErrors() {
        ModuleType<CycleA, TestAttachment> a = register("test:a", CycleA.class, CycleA::new);
        register("test:b", CycleB.class, CycleB::new);
        IllegalStateException error = assertThrows(IllegalStateException.class, () -> system.subscribe("test", a));
        assertEquals("Module dependency cycle: test:a -> test:b -> test:a", error.getMessage());
    }

    private byte[] save(TestAttachment holder, java.util.function.Predicate<ModuleType<?, ?>> filter) {
        DataBuffer buffer = new ByteArrayDataBuffer();
        system.save(holder, buffer, system.specs().context(Encoding.KEYED), filter);
        return buffer.takeBytes(buffer.readable());
    }

    private void load(TestAttachment holder, byte[] bytes) {
        DataContext context = system.specs().context(Encoding.KEYED);
        system.load(holder, new ByteArrayDataBuffer(bytes), context);
    }

    /**
     * a is saved before b, so onLoad has to wait for b to be read.
     */
    @Test
    void loadFillsFields() {
        ModuleType<A, TestAttachment> a = register("test:a", A.class, A::new);
        ModuleType<B, TestAttachment> b = register("test:b", B.class, B::new);
        system.subscribe("test", a);
        TestAttachment original = holder();
        a.attach(original);
        byte[] saved = save(original, type -> true);
        TestAttachment loaded = holder();
        load(loaded, saved);
        assertNotNull(b.get(loaded));
        assertSame(b.get(loaded), a.get(loaded).b());
        assertSame(b.get(loaded), a.get(loaded).seenOnLoad);
    }

    @Test
    void loadAttachesMissingRequiredFresh() {
        ModuleType<A, TestAttachment> a = register("test:a", A.class, A::new);
        ModuleType<B, TestAttachment> b = register("test:b", B.class, B::new);
        system.subscribe("test", a);
        TestAttachment original = holder();
        a.attach(original);
        byte[] saved = save(original, type -> type == a);
        TestAttachment loaded = holder();
        load(loaded, saved);
        assertNotNull(b.get(loaded));
        assertSame(b.get(loaded), a.get(loaded).b());
    }

    @Test
    void attachFromDormantDataFillsFields() {
        ModuleType<A, TestAttachment> a = register("test:a", A.class, A::new);
        ModuleType<B, TestAttachment> b = register("test:b", B.class, B::new);
        TestAttachment original = holder();
        system.subscribe("test", a);
        a.attach(original);
        byte[] saved = save(original, type -> true);
        system.unsubscribe("test", a);
        TestAttachment loaded = holder();
        load(loaded, saved);
        assertNull(a.get(loaded));
        system.subscribe("test", a);
        A module = a.attach(loaded);
        assertSame(b.get(loaded), module.b());
    }

    @Test
    void parentIsSetOnChild() {
        ModuleType<Machine, TestAttachment> machineType = register("test:machine", Machine.class, Machine::new);
        ModuleType<Child, ModuleAttachment> childType = system.register(ModuleType.builder(() -> "test:child", Child.class, system.moduleAttachments(), Child::new).build());
        system.subscribe("test", childType);
        assertTrue(machineType.isEnabled());
        Machine machine = machineType.attach(holder());
        Child child = childType.attach(machine.children());
        assertSame(machine, child.machine);
        assertSame(machine, child.seenOnAttach);
        childType.detach(machine.children());
        assertNull(child.machine);
    }

    @Test
    void parentIsSetOnLoad() {
        ModuleType<Machine, TestAttachment> machineType = register("test:machine", Machine.class, Machine::new);
        ModuleType<Child, ModuleAttachment> childType = system.register(ModuleType.builder(() -> "test:child", Child.class, system.moduleAttachments(), Child::new).build());
        system.subscribe("test", childType);
        TestAttachment original = holder();
        childType.attach(machineType.attach(original).children());
        byte[] saved = save(original, type -> true);
        TestAttachment loaded = holder();
        load(loaded, saved);
        Machine machine = machineType.get(loaded);
        assertSame(machine, childType.get(machine.children()).machine);
    }

    @Test
    void wrongParentTypeThrows() {
        register("test:machine", Machine.class, Machine::new);
        ModuleType<OtherMachine, TestAttachment> otherType = register("test:other", OtherMachine.class, OtherMachine::new);
        ModuleType<Child, ModuleAttachment> childType = system.register(ModuleType.builder(() -> "test:child", Child.class, system.moduleAttachments(), Child::new).build());
        system.subscribe("test", childType);
        system.subscribe("test", otherType);
        OtherMachine other = otherType.attach(holder());
        assertThrows(IllegalStateException.class, () -> childType.attach(other.children()));
        assertNull(childType.get(other.children()));
    }

    @Test
    void parentOnNonChildHolderThrows() {
        ModuleType<Orphan, TestAttachment> orphanType = register("test:orphan", Orphan.class, Orphan::new);
        register("test:machine", Machine.class, Machine::new);
        system.subscribe("test", orphanType);
        assertThrows(IllegalStateException.class, () -> orphanType.attach(holder()));
    }

    @Test
    void anyParentFieldTakesAnyModule() {
        ModuleType<OtherMachine, TestAttachment> otherType = register("test:other", OtherMachine.class, OtherMachine::new);
        ModuleType<AnyParentChild, ModuleAttachment> childType = system.register(ModuleType.builder(() -> "test:any", AnyParentChild.class, system.moduleAttachments(), AnyParentChild::new).build());
        system.subscribe("test", childType);
        assertFalse(otherType.isEnabled());
        system.subscribe("test", otherType);
        OtherMachine other = otherType.attach(holder());
        assertSame(other, childType.attach(other.children()).parent);
    }

    @Test
    void bothAnnotationsWorkTogether() {
        ModuleType<Machine, TestAttachment> machineType = register("test:machine", Machine.class, Machine::new);
        ModuleType<Sibling, ModuleAttachment> siblingType = system.register(ModuleType.builder(() -> "test:sibling", Sibling.class, system.moduleAttachments(), Sibling::new).build());
        ModuleType<Both, ModuleAttachment> bothType = system.register(ModuleType.builder(() -> "test:both", Both.class, system.moduleAttachments(), Both::new).build());
        system.subscribe("test", bothType);
        assertTrue(machineType.isEnabled());
        assertTrue(siblingType.isEnabled());
        Machine machine = machineType.attach(holder());
        Both both = bothType.attach(machine.children());
        assertSame(machine, both.machine);
        assertSame(siblingType.get(machine.children()), both.sibling);
    }

    @Test
    void privateAndInheritedFieldsAreFilled() {
        ModuleType<Inheriting, TestAttachment> type = register("test:inheriting", Inheriting.class, Inheriting::new);
        ModuleType<B, TestAttachment> b = register("test:b", B.class, B::new);
        ModuleType<C, TestAttachment> c = register("test:c", C.class, C::new);
        system.subscribe("test", type);
        TestAttachment holder = holder();
        Inheriting module = type.attach(holder);
        assertSame(b.get(holder), module.superB());
        assertSame(c.get(holder), module.ownC());
    }

    @Test
    void freezeRejectsARequiredClassThatIsNotRegistered() {
        register("test:chain_a", ChainA.class, ChainA::new);
        IllegalStateException error = assertThrows(IllegalStateException.class, system::freeze);
        assertTrue(error.getMessage().contains("test:chain_a"));
    }

    @Test
    void freezeRejectsACycle() {
        register("test:cycle_a", CycleA.class, CycleA::new);
        register("test:cycle_b", CycleB.class, CycleB::new);
        assertThrows(IllegalStateException.class, system::freeze);
    }

    @Test
    void oneBadTypeDoesNotStopTheBatch() {
        ModuleType<Exploding, TestAttachment> broken = ModuleType.builder(() -> "test:exploding", Exploding.class, attachmentType, Exploding::new).autoAttach().build();
        system.register(broken);
        ModuleType<B, TestAttachment> good = ModuleType.builder(() -> "test:b", B.class, attachmentType, B::new).autoAttach().build();
        system.register(good);
        List<String> errors = new ArrayList<>();
        system.errorHandler((message, error) -> errors.add(message));
        system.subscribe("test", broken);
        system.subscribe("test", good);
        TestAttachment holder = holder();
        system.applyRules(holder);
        assertEquals(1, errors.size());
        assertNotNull(good.get(holder));
    }

    @Test
    void usedTypesSubscribeOnFirstAttachAndRelease() {
        ModuleType<C, TestAttachment> c = register("test:c", C.class, C::new);
        ModuleType<B, TestAttachment> b = system.register(ModuleType.builder(() -> "test:b", B.class, attachmentType, B::new).uses(c).build());
        system.subscribe("test", b);
        assertFalse(c.isEnabled(), "subscribing a type shouldn't subscribe what it uses");
        b.attach(holder());
        assertTrue(c.isEnabled() && b.isInUse(), "attaching should subscribe what the type uses");
        assertEquals(Set.of(ModuleSystem.usedBy(b)), system.subscribers(c));
        system.releaseUses();
        assertFalse(c.isEnabled() || b.isInUse(), "releasing should drop the use subscriptions");
        system.followUses(false);
        b.attach(holder());
        assertFalse(c.isEnabled(), "with uses off, attaching shouldn't subscribe anything");
    }
}
