package xyz.volcanobay.empiric.core.module;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.EmpiricEngine;
import xyz.volcanobay.empiric.core.EmpiricEngineTest.TestAttachment;
import xyz.volcanobay.empiric.core.EmpiricEngineTest.TestAttachmentType;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

public class DirectedEventTest {

    public static final class Damage extends CancellableEvent {

        final List<String> seen = new ArrayList<>();
        double amount;

        Damage(double amount) {
            this.amount = amount;
        }
    }

    public static final class Armor extends Module<TestAttachment> {

        @Subscribe(before = "test:health")
        private void reduce(Damage damage) {
            damage.seen.add("armor");
            damage.amount *= 0.5;
        }
    }

    public static final class Health extends Module<TestAttachment> {

        double hp = 10;

        @Subscribe
        void hurt(Damage damage) {
            damage.seen.add("health");
            hp -= damage.amount;
        }
    }

    public static final class Shield extends Module<TestAttachment> {

        @Subscribe(before = "test:armor")
        void block(Damage damage) {
            damage.seen.add("shield");
            damage.cancel();
        }
    }

    public static final class Loop extends Module<TestAttachment> {

        @Subscribe(before = "test:health")
        void first(Damage damage) {
        }
    }

    public static final class LoopBack extends Module<TestAttachment> {

        @Subscribe(after = "test:health", before = "test:loop")
        void second(Damage damage) {
        }
    }

    public static final class Thrower extends Module<TestAttachment> {

        @Subscribe
        void fail(Damage damage) {
            throw new IllegalStateException("boom");
        }
    }

    public static class Bad extends Module<TestAttachment> {

        @Subscribe
        void twoArguments(Damage damage, String extra) {
        }
    }

    private EmpiricEngine engine;
    private ModuleSystem system;
    private TestAttachmentType attachmentType;
    private final List<String> errors = new ArrayList<>();

    @BeforeEach
    void setUp() {
        engine = new EmpiricEngine();
        system = engine.modules();
        system.errorHandler((message, error) -> errors.add(message));
        attachmentType = system.registerAttachment(new TestAttachmentType());
        errors.clear();
    }

    private <M extends Module<TestAttachment>> ModuleType<M, TestAttachment> register(String id, Class<M> moduleClass, Supplier<M> factory) {
        ModuleType<M, TestAttachment> type = ModuleType.builder(() -> id, moduleClass, attachmentType, factory).build();
        system.register(type);
        system.subscribe("test", type);
        return type;
    }

    @Test
    void raiseRunsListenersInOrder() {
        ModuleType<Health, TestAttachment> health = register("test:health", Health.class, Health::new);
        ModuleType<Armor, TestAttachment> armor = register("test:armor", Armor.class, Armor::new);
        TestAttachment holder = new TestAttachment(attachmentType);
        health.attach(holder);
        armor.attach(holder);
        Damage damage = system.raise(holder, new Damage(4));
        assertEquals(List.of("armor", "health"), damage.seen);
        assertEquals(8, health.get(holder).hp);
    }

    @Test
    void raiseSkipsModulesTheAttachmentLacks() {
        ModuleType<Health, TestAttachment> health = register("test:health", Health.class, Health::new);
        register("test:armor", Armor.class, Armor::new);
        TestAttachment holder = new TestAttachment(attachmentType);
        health.attach(holder);
        assertEquals(List.of("health"), system.raise(holder, new Damage(4)).seen);
        assertEquals(6, health.get(holder).hp);
    }

    @Test
    void cancellingStopsDispatch() {
        ModuleType<Health, TestAttachment> health = register("test:health", Health.class, Health::new);
        ModuleType<Armor, TestAttachment> armor = register("test:armor", Armor.class, Armor::new);
        ModuleType<Shield, TestAttachment> shield = register("test:shield", Shield.class, Shield::new);
        TestAttachment holder = new TestAttachment(attachmentType);
        health.attach(holder);
        armor.attach(holder);
        shield.attach(holder);
        Damage damage = system.raise(holder, new Damage(4));
        assertTrue(damage.isCancelled());
        assertEquals(List.of("shield"), damage.seen);
        assertEquals(10, health.get(holder).hp);
    }

    @Test
    void keyedListenersJoinTheOrder() {
        ModuleType<Health, TestAttachment> health = register("test:health", Health.class, Health::new);
        health.listen("other", ModuleEvent.of(Damage.class), (module, damage) -> damage.seen.add("listener"), EventOrder.before("test:health"));
        TestAttachment holder = new TestAttachment(attachmentType);
        health.attach(holder);
        assertEquals(List.of("listener", "health"), system.raise(holder, new Damage(1)).seen);
        health.unlisten("other");
        assertEquals(List.of("health"), system.raise(holder, new Damage(1)).seen);
    }

    @Test
    void fireOnOneModuleReachesSubscribeMethods() {
        ModuleType<Health, TestAttachment> health = register("test:health", Health.class, Health::new);
        TestAttachment holder = new TestAttachment(attachmentType);
        Health module = health.attach(holder);
        health.fire(module, ModuleEvent.of(Damage.class), new Damage(3));
        assertEquals(7, module.hp);
    }

    @Test
    void throwingListenerIsReportedAndOthersRun() {
        ModuleType<Thrower, TestAttachment> thrower = register("test:thrower", Thrower.class, Thrower::new);
        ModuleType<Health, TestAttachment> health = register("test:health", Health.class, Health::new);
        TestAttachment holder = new TestAttachment(attachmentType);
        thrower.attach(holder);
        health.attach(holder);
        system.raise(holder, new Damage(2));
        assertEquals(8, health.get(holder).hp);
        assertEquals(1, errors.size());
    }

    @Test
    void cycleThrows() {
        register("test:health", Health.class, Health::new);
        register("test:loop", Loop.class, Loop::new);
        register("test:loop_back", LoopBack.class, LoopBack::new);
        TestAttachment holder = new TestAttachment(attachmentType);
        assertThrows(IllegalStateException.class, () -> system.raise(holder, new Damage(1)));
    }

    @Test
    void badSignatureFailsOnRegister() {
        assertThrows(IllegalStateException.class, () -> register("test:bad", Bad.class, Bad::new));
    }

    @Test
    void sameClassGivesSameEvent() {
        assertSame(ModuleEvent.of(Damage.class), ModuleEvent.of(Damage.class));
        assertEquals(Damage.class.getName(), ModuleEvent.of(Damage.class).id());
    }
}
