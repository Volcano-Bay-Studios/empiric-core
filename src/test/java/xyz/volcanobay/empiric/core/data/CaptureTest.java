package xyz.volcanobay.empiric.core.data;

import org.junit.jupiter.api.Test;
import xyz.volcanobay.empiric.core.data.spec.DefaultSpecs;

import java.util.*;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CaptureTest {

    @SelfSpec
    public static class Leaf {

        @Data
        public int value;

        public Leaf() {
        }

        Leaf(int value) {
            this.value = value;
        }
    }

    @SelfSpec
    public static class Middle {

        @Data
        public final Leaf leaf;

        Middle(Leaf leaf) {
            this.leaf = leaf;
        }
    }

    @SelfSpec
    public static class Top {

        @Data
        public Middle middle;
    }

    public record Holder(List<Integer> numbers) {
    }

    @SelfSpec
    public static class Container {

        @Data
        public List<Leaf> list = new ArrayList<>();

        @Data
        public Map<String, Leaf> map = new LinkedHashMap<>();

        @Data
        public Set<Leaf> set = new HashSet<>();

        @Data
        public Holder holder = new Holder(new ArrayList<>());

        @Data
        public Optional<Leaf> optional = Optional.empty();

        @Data
        public Leaf[] array = new Leaf[0];
    }

    public interface Shape {
    }

    @SelfSpec
    public static class Circle implements Shape {

        @Data
        public int radius;
    }

    @SelfSpec
    public static class Drawing {

        @Data
        public Shape shape;
    }

    private static SpecRegistry registry() {
        SpecRegistry registry = new SpecRegistry();
        DefaultSpecs.register(registry);
        registry.polymorphic(Shape.class).register("circle", Circle.class);
        return registry;
    }

    @SuppressWarnings("unchecked")
    private static <T> Object capture(SpecRegistry registry, T value) {
        return registry.specOf(value).capture(value);
    }

    @SuppressWarnings("unchecked")
    private static <T> boolean matches(SpecRegistry registry, T value, Object image) {
        return registry.specOf(value).matches(value, image);
    }

    private static Container container() {
        Container container = new Container();
        container.list.add(new Leaf(1));
        container.map.put("a", new Leaf(2));
        container.set.add(new Leaf(3));
        container.holder.numbers().add(4);
        container.optional = Optional.of(new Leaf(5));
        container.array = new Leaf[]{new Leaf(6)};
        return container;
    }

    @Test
    void middleWithoutConstructor() {
        SpecRegistry registry = registry();
        Top top = new Top();
        top.middle = new Middle(new Leaf(1));
        Object image = capture(registry, top);
        assertTrue(matches(registry, top, image));
        assertTrue(matches(registry, top, capture(registry, top)));
        top.middle.leaf.value = 2;
        assertFalse(matches(registry, top, image));
    }

    @Test
    void unchangedValueMatchesFreshCapture() {
        SpecRegistry registry = registry();
        Container container = container();
        assertTrue(matches(registry, container, capture(registry, container)));
    }

    @Test
    void recordWithList() {
        SpecRegistry registry = registry();
        Container container = container();
        Object image = capture(registry, container);
        container.holder.numbers().add(5);
        assertFalse(matches(registry, container, image));
    }

    @Test
    void listOfObjects() {
        SpecRegistry registry = registry();
        Container container = container();
        Object image = capture(registry, container);
        container.list.get(0).value = 9;
        assertFalse(matches(registry, container, image));
    }

    @Test
    void mapOfObjects() {
        SpecRegistry registry = registry();
        Container container = container();
        Object image = capture(registry, container);
        container.map.get("a").value = 9;
        assertFalse(matches(registry, container, image));
    }

    @Test
    void setOfObjects() {
        SpecRegistry registry = registry();
        Container container = container();
        Object image = capture(registry, container);
        container.set.iterator().next().value = 9;
        assertFalse(matches(registry, container, image));
        Container other = container();
        Spec<Container> spec = registry.spec(Container.class);
        assertTrue(spec.same(other, spec.copy(other)));
    }

    @Test
    void optionalOfObject() {
        SpecRegistry registry = registry();
        Container container = container();
        Object image = capture(registry, container);
        container.optional.get().value = 9;
        assertFalse(matches(registry, container, image));
        container.optional = Optional.empty();
        assertFalse(matches(registry, container, image));
    }

    @Test
    void objectArray() {
        SpecRegistry registry = registry();
        Container container = container();
        Object image = capture(registry, container);
        container.array[0].value = 9;
        assertFalse(matches(registry, container, image));
    }

    @Test
    void polymorphicField() {
        SpecRegistry registry = registry();
        Drawing drawing = new Drawing();
        Circle circle = new Circle();
        circle.radius = 1;
        drawing.shape = circle;
        Object image = capture(registry, drawing);
        assertTrue(matches(registry, drawing, image));
        circle.radius = 2;
        assertFalse(matches(registry, drawing, image));
    }
}
