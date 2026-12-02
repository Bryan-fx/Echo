package me.bryanfx.echo;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Logger;

import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;

/** Immutable snapshot of the tracking-related config, rebuilt on reload. */
public final class Settings {
    private static final List<String> DEFAULT_ECONOMY = List.of("pay", "eco", "money");
    private static final List<String> DEFAULT_ADMIN = List.of("op", "deop", "ban", "ban-ip", "banip", "pardon",
            "pardon-ip", "unban", "kick", "whitelist", "gamemode", "give", "clear", "tp", "teleport", "setblock",
            "fill", "summon", "kill", "effect", "enchant", "xp", "experience", "time", "weather", "gamerule",
            "difficulty", "stop", "reload");

    public final boolean blockBreak;
    public final boolean blockPlace;
    public final boolean crafting;
    public final boolean interactions;
    public final boolean containerTransactions;
    public final boolean valuableTransfers;
    public final boolean playerDeaths;
    public final boolean economy;
    public final boolean adminActions;

    public final Set<Material> valuableItems;
    public final Set<Material> ignoredBlocks;
    public final Set<String> ignoredWorlds;
    public final Set<String> economyCommands;
    public final Set<String> adminCommands;

    public final int maxResults;
    public final int defaultRadius;
    public final int maxRadius;

    private Settings(FileConfiguration c, Logger log) {
        blockBreak = c.getBoolean("tracking.normal.block-break", true);
        blockPlace = c.getBoolean("tracking.normal.block-place", true);
        crafting = c.getBoolean("tracking.normal.crafting", true);
        interactions = c.getBoolean("tracking.normal.interactions", true);
        containerTransactions = c.getBoolean("tracking.critical.container-transactions", true);
        valuableTransfers = c.getBoolean("tracking.critical.valuable-item-transfers", true);
        playerDeaths = c.getBoolean("tracking.critical.player-deaths", true);
        economy = c.getBoolean("tracking.critical.economy-transactions", true);
        adminActions = c.getBoolean("tracking.critical.admin-actions", true);

        valuableItems = materials(c.getStringList("valuable-items"), log, "valuable-items");
        ignoredBlocks = materials(c.getStringList("ignored-blocks"), log, "ignored-blocks");
        ignoredWorlds = new HashSet<>(c.getStringList("ignored-worlds"));
        economyCommands = lower(listOr(c, "economy.commands", DEFAULT_ECONOMY));
        adminCommands = lower(listOr(c, "admin.commands", DEFAULT_ADMIN));

        maxResults = Math.max(1, c.getInt("search.max-results", 20));
        defaultRadius = Math.max(1, c.getInt("search.default-radius", 10));
        maxRadius = Math.max(defaultRadius, c.getInt("search.max-radius", 100));
    }

    public static Settings load(FileConfiguration config, Logger log) {
        return new Settings(config, log);
    }

    public boolean isIgnoredWorld(String world) {
        return ignoredWorlds.contains(world);
    }

    public boolean isValuable(Material material) {
        return valuableItems.contains(material);
    }

    public boolean isIgnoredBlock(Material material) {
        return ignoredBlocks.contains(material);
    }

    private static List<String> listOr(FileConfiguration c, String path, List<String> fallback) {
        return c.isList(path) ? c.getStringList(path) : fallback;
    }

    private static Set<String> lower(List<String> values) {
        Set<String> set = new HashSet<>();
        for (String value : values) {
            set.add(value.toLowerCase(Locale.ROOT));
        }
        return set;
    }

    private static Set<Material> materials(List<String> names, Logger log, String path) {
        Set<Material> set = EnumSet.noneOf(Material.class);
        for (String name : names) {
            Material material = Material.matchMaterial(name);
            if (material == null) {
                log.warning("Unknown material '" + name + "' in config section '" + path + "'");
            } else {
                set.add(material);
            }
        }
        return set;
    }
}
