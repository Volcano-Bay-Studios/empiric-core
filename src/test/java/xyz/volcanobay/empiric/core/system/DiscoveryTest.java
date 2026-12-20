package xyz.volcanobay.empiric.core.system;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.module.Side;
import xyz.volcanobay.empiric.core.registry.support.TestAdapter;
import xyz.volcanobay.empiric.core.system.fixtures.Dep;
import xyz.volcanobay.empiric.core.system.fixtures.Stepper;
import xyz.volcanobay.empiric.core.world.Entity;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DiscoveryTest {

    @Test
    void scannedSystemsAreRegisteredInjectedAndRun() {
        Env env = new Env();
        TestAdapter<Dep> deps = new TestAdapter<>("test:dep", Dep.class);
        env.engine.registries().bindAdapter(deps, true);
        env.engine.scan(Stepper.class, "test");
        env.start();
        Entity entity = env.spawn();
        env.pos.attach(entity);
        env.run();
        env.run();
        assertEquals(2.0, entity.get(env.pos).x);
        assertNotNull(Stepper.lastDep);
        assertSame(deps.registered.get("test:dep"), Stepper.lastDep.get());
        List<UnitInfo> infos = env.engine.systems().describe(Side.SERVER);
        assertEquals(1, infos.size());
        assertEquals("test:stepper#run", infos.get(0).id());
        assertEquals("fixtures", infos.get(0).group());
    }
}
