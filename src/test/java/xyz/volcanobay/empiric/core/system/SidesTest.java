package xyz.volcanobay.empiric.core.system;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.module.Side;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SidesTest {

    public static final class Counter {

        int count;
    }

    public interface Shape {
    }

    public static final class Square implements Shape {
    }

    @EmpiricSystem(sides = {Side.SERVER, Side.CLIENT})
    public static class BothSides {

        static final List<BothSides> MADE = new ArrayList<>();

        public BothSides() {
            MADE.add(this);
        }

        @Execute
        public void run(@Resource Counter counter) {
            counter.count++;
        }
    }

    @EmpiricSystem
    public static class TakesShape {

        @Execute
        @ParallelSafe
        public void run(@Resource Shape shape) {
        }
    }

    @EmpiricSystem
    public static class TakesSquare {

        @Execute
        @ParallelSafe
        public void run(@Resource Square square) {
        }
    }

    @Test
    void eachSideGetsItsOwnInstance() {
        BothSides.MADE.clear();
        BothSides first = new BothSides();
        Env env = new Env().add(first);
        env.engine.systems().resources().put(Side.SERVER, Counter.class, new Counter());
        env.engine.systems().resources().put(Side.CLIENT, Counter.class, new Counter());
        env.start();
        assertEquals(2, BothSides.MADE.size());
        assertSame(first, BothSides.MADE.get(0));
        assertNotSame(BothSides.MADE.get(0), BothSides.MADE.get(1));
    }

    @Test
    void eachSideGetsItsOwnResource() {
        Counter server = new Counter();
        Counter client = new Counter();
        Env env = new Env().add(new BothSides());
        env.engine.systems().resources().put(Side.SERVER, Counter.class, server);
        env.engine.systems().resources().put(Side.CLIENT, Counter.class, client);
        env.start();
        env.run();
        env.run();
        env.engine.systems().run(Side.CLIENT, SystemPhase.DEFAULT, 0.05);
        assertEquals(2, server.count);
        assertEquals(1, client.count);
    }

    @Test
    void sharingAResourceThatIsntThreadSafeThrows() {
        Resources resources = new Env().engine.systems().resources();
        assertThrows(IllegalArgumentException.class, () -> resources.put(Counter.class, new Counter()));
    }

    @Test
    void aSideResourceFallsBackToTheSharedOne() {
        Resources resources = new Env().engine.systems().resources();
        resources.threadSafe(Counter.class);
        Counter shared = new Counter();
        resources.put(Counter.class, shared);
        assertSame(shared, resources.get(Side.CLIENT, Counter.class));
        Counter own = new Counter();
        resources.put(Side.CLIENT, Counter.class, own);
        assertSame(own, resources.get(Side.CLIENT, Counter.class));
        assertSame(shared, resources.get(Side.SERVER, Counter.class));
    }

    @Test
    void resourcesOfRelatedTypesConflict() {
        Env env = new Env().add(new TakesShape()).add(new TakesSquare());
        env.engine.systems().resources().put(Side.SERVER, Square.class, new Square());
        env.start();
        List<UnitInfo> infos = env.engine.systems().describe(Side.SERVER);
        assertEquals(2, infos.size());
        assertNotEquals(infos.get(0).wave(), infos.get(1).wave());
    }
}
