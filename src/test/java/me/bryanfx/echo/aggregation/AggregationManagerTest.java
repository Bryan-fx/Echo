package me.bryanfx.echo.aggregation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import org.bukkit.Location;
import org.junit.jupiter.api.Test;

import me.bryanfx.echo.model.HistoryEvent;
import me.bryanfx.echo.model.Importance;

class AggregationManagerTest {
    private final AtomicLong now = new AtomicLong(1_000_000L);
    // window 180s, idle 10s, 16 block radius
    private final AggregationManager manager = new AggregationManager(true, 180, 10, 16, now::get);

    private static HistoryEvent broke(String player, String material, int x) {
        return new HistoryEvent("u-" + player, player, "broke", material, 1, "world",
                new Location(null, x, 64, 0), Importance.NORMAL);
    }

    @Test
    void nearbyRepeatsMergeIntoOneEntry() {
        for (int i = 0; i < 47; i++) {
            manager.add(broke("Bryan", "STONE", i % 5));
            now.addAndGet(3000);
        }
        now.addAndGet(10_000);
        List<HistoryEvent> out = manager.drain(false);
        assertEquals(1, out.size());
        assertEquals(47, out.get(0).amount());
        assertTrue(out.get(0).durationSeconds() >= 120);
    }

    @Test
    void farApartOrDifferentMaterialsStaySeparate() {
        manager.add(broke("Bryan", "STONE", 0));
        manager.add(broke("Bryan", "STONE", 100));
        manager.add(broke("Bryan", "DIRT", 0));
        manager.add(broke("Alex", "STONE", 0));
        assertEquals(4, manager.drain(true).size());
    }

    @Test
    void entriesAreHeldUntilIdle() {
        manager.add(broke("Bryan", "STONE", 0));
        now.addAndGet(5_000);
        assertTrue(manager.drain(false).isEmpty());
        now.addAndGet(6_000);
        assertEquals(1, manager.drain(false).size());
        assertEquals(0, manager.pendingCount());
    }

    @Test
    void windowExpiryStartsNewEntry() {
        manager.add(broke("Bryan", "STONE", 0));
        for (int i = 0; i < 20; i++) {         // keeps the first entry busy past the 180s window
            now.addAndGet(9_500);
            manager.add(broke("Bryan", "STONE", 0));
        }
        List<HistoryEvent> out = manager.drain(true);
        assertTrue(out.size() >= 2);
        assertEquals(21, out.stream().mapToInt(HistoryEvent::amount).sum());
    }
}
