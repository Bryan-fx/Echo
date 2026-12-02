package me.bryanfx.echo.model;

import java.time.Instant;

import org.bukkit.Location;

/**
 * One recorded (or aggregated) history entry.
 *
 * @param durationSeconds time span covered by an aggregated entry (0 for single events)
 * @param detail          free text: a transfer destination, a command, a death cause...
 */
public record HistoryEvent(
        String playerUuid,
        String playerName,
        String action,
        String material,
        int amount,
        String world,
        Location location,
        Importance importance,
        Instant createdAt,
        int durationSeconds,
        String detail) {

    public HistoryEvent(String playerUuid, String playerName, String action, String material, int amount,
                        String world, Location location, Importance importance) {
        this(playerUuid, playerName, action, material, amount, world, location, importance,
                Instant.now(), 0, null);
    }

    public HistoryEvent(String playerUuid, String playerName, String action, String material, int amount,
                        String world, Location location, Importance importance, String detail) {
        this(playerUuid, playerName, action, material, amount, world, location, importance,
                Instant.now(), 0, detail);
    }
}
