package me.bryanfx.echo.model;

import org.bukkit.Location;

import java.time.Instant;

public record HistoryEvent(
        String playerUuid,
        String playerName,
        String action,
        String material,
        int amount,
        String world,
        Location location,
        Importance importance,
        Instant createdAt) {

    public HistoryEvent(String playerUuid, String playerName, String action, String material, int amount,
                        String world, Location location, Importance importance) {
        this(playerUuid, playerName, action, material, amount, world, location, importance, Instant.now());
    }
}
