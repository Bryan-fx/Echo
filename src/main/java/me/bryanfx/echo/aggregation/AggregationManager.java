package me.bryanfx.echo.aggregation;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

import org.bukkit.Location;

import me.bryanfx.echo.model.HistoryEvent;

/**
 * Merges repeated events (same player, action, material, world) that happen close together in
 * space and time into one summary entry, e.g. "Bryan broke stone x47 over 3 minutes".
 *
 * Thread-safe: events are added from the main thread and drained from an async timer.
 */
public final class AggregationManager {
    private final boolean enabled;
    private final long windowMillis;
    private final long idleMillis;
    private final double maxDistanceSquared;
    private final LongSupplier clock;
    private final Object lock = new Object();
    private final Map<String, List<Entry>> pending = new HashMap<>();

    public AggregationManager(boolean enabled, long windowSeconds, long idleSeconds, double maxDistanceBlocks) {
        this(enabled, windowSeconds, idleSeconds, maxDistanceBlocks, System::currentTimeMillis);
    }

    public AggregationManager(boolean enabled, long windowSeconds, long idleSeconds, double maxDistanceBlocks,
                              LongSupplier clock) {
        this.enabled = enabled;
        this.windowMillis = Math.max(1, windowSeconds) * 1000L;
        this.idleMillis = Math.max(1, idleSeconds) * 1000L;
        this.maxDistanceSquared = maxDistanceBlocks * maxDistanceBlocks;
        this.clock = clock;
    }

    public boolean isEnabled() {
        return enabled;
    }

    /** Adds an event, merging it into a matching pending entry when possible. */
    public void add(HistoryEvent event) {
        long now = clock.getAsLong();
        synchronized (lock) {
            List<Entry> entries = pending.computeIfAbsent(keyOf(event), key -> new ArrayList<>());
            for (Entry entry : entries) {
                if (entry.accepts(event, now, windowMillis, maxDistanceSquared)) {
                    entry.merge(event.amount(), now);
                    return;
                }
            }
            entries.add(new Entry(event, now));
        }
    }

    /**
     * Removes and returns finished entries: idle for the flush interval, older than the window,
     * or everything when {@code all} is true (shutdown / reload).
     */
    public List<HistoryEvent> drain(boolean all) {
        long now = clock.getAsLong();
        List<HistoryEvent> ready = new ArrayList<>();
        synchronized (lock) {
            for (List<Entry> entries : pending.values()) {
                Iterator<Entry> iterator = entries.iterator();
                while (iterator.hasNext()) {
                    Entry entry = iterator.next();
                    if (all || now - entry.lastMillis >= idleMillis || now - entry.firstMillis >= windowMillis) {
                        ready.add(entry.toEvent());
                        iterator.remove();
                    }
                }
            }
            pending.values().removeIf(List::isEmpty);
        }
        return ready;
    }

    public int pendingCount() {
        synchronized (lock) {
            return pending.values().stream().mapToInt(List::size).sum();
        }
    }

    private static String keyOf(HistoryEvent e) {
        return String.join("\u0000", String.valueOf(e.playerUuid()), e.playerName(), e.action(),
                String.valueOf(e.material()), String.valueOf(e.world()), e.importance().name(),
                String.valueOf(e.detail()));
    }

    private static final class Entry {
        private final HistoryEvent template;
        private final long firstMillis;
        private long lastMillis;
        private int amount;

        Entry(HistoryEvent template, long now) {
            this.template = template;
            this.firstMillis = now;
            this.lastMillis = now;
            this.amount = template.amount();
        }

        boolean accepts(HistoryEvent event, long now, long windowMillis, double maxDistanceSquared) {
            if (now - firstMillis > windowMillis) {
                return false;
            }
            Location a = template.location();
            Location b = event.location();
            if (a == null || b == null) {
                return true;
            }
            double dx = a.getX() - b.getX();
            double dy = a.getY() - b.getY();
            double dz = a.getZ() - b.getZ();
            return dx * dx + dy * dy + dz * dz <= maxDistanceSquared;
        }

        void merge(int extra, long now) {
            amount += extra;
            lastMillis = now;
        }

        HistoryEvent toEvent() {
            return new HistoryEvent(template.playerUuid(), template.playerName(), template.action(),
                    template.material(), amount, template.world(), template.location(), template.importance(),
                    Instant.ofEpochMilli(firstMillis), (int) ((lastMillis - firstMillis) / 1000L),
                    template.detail());
        }
    }
}
