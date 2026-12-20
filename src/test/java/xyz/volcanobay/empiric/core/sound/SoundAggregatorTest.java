package xyz.volcanobay.empiric.core.sound;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SoundAggregatorTest {

    private static final double EPSILON = 1e-5;

    @Test
    void gainsAddByPower() {
        SoundAggregator aggregator = new SoundAggregator(1, 2);
        aggregator.begin();
        aggregator.add(1, 0, 0, 0, 3, 0);
        aggregator.add(1, 0, 0, 0, 4, 0);
        aggregator.end(key -> {
        });
        assertEquals(5, aggregator.groups().iterator().next().gain(), EPSILON);
    }

    @Test
    void positionAndInputsFavourLoudEmitters() {
        SoundAggregator aggregator = new SoundAggregator(1, 2);
        aggregator.begin();
        aggregator.add(1, 0, 0, 0, 1, 0);
        aggregator.add(1, 10, 0, 0, 3, 1);
        aggregator.end(key -> {
        });
        SoundAggregator.Group group = aggregator.groups().iterator().next();
        assertEquals(9, group.x(), EPSILON);
        assertEquals(0.9, group.input(0), EPSILON);
    }

    @Test
    void groupsStaySeparate() {
        SoundAggregator aggregator = new SoundAggregator(0, 2);
        aggregator.begin();
        aggregator.add(1, 0, 0, 0, 1);
        aggregator.add(2, 0, 0, 0, 1);
        aggregator.end(key -> {
        });
        assertEquals(2, aggregator.groups().size());
    }

    @Test
    void emptyGroupGoesSilentThenExpires() {
        SoundAggregator aggregator = new SoundAggregator(0, 2);
        List<Long> removed = new ArrayList<>();
        aggregator.begin();
        aggregator.add(7, 1, 2, 3, 1);
        aggregator.end(removed::add);
        for (int i = 0; i < 2; i++) {
            aggregator.begin();
            aggregator.end(removed::add);
            assertEquals(0, aggregator.groups().iterator().next().gain());
            assertEquals(1, aggregator.groups().iterator().next().x(), EPSILON);
        }
        assertTrue(removed.isEmpty());
        aggregator.begin();
        aggregator.end(removed::add);
        assertEquals(List.of(7L), removed);
        assertTrue(aggregator.groups().isEmpty());
    }

    @Test
    void returningEmitterResetsGrace() {
        SoundAggregator aggregator = new SoundAggregator(0, 1);
        List<Long> removed = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            aggregator.begin();
            aggregator.add(1, 0, 0, 0, 1);
            aggregator.end(removed::add);
            aggregator.begin();
            aggregator.end(removed::add);
        }
        assertTrue(removed.isEmpty());
    }

    @Test
    void silentEmitterIsIgnoredAndWrongInputCountThrows() {
        SoundAggregator aggregator = new SoundAggregator(1, 1);
        aggregator.begin();
        aggregator.add(1, 0, 0, 0, 0, 1);
        aggregator.add(2, 0, 0, 0, Float.NaN, 1);
        aggregator.end(key -> {
        });
        assertTrue(aggregator.groups().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> aggregator.add(1, 0, 0, 0, 1));
    }
}
