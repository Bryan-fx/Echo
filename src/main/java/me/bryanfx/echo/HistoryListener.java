package me.bryanfx.echo;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.Container;
import org.bukkit.block.DoubleChest;
import org.bukkit.block.data.Openable;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.server.ServerCommandEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import me.bryanfx.echo.model.HistoryEvent;
import me.bryanfx.echo.model.Importance;

public final class HistoryListener implements Listener {
    private final EchoPlugin plugin;

    /** Container contents when a player opened it. Main thread only. */
    private final Map<UUID, Snapshot> openContainers = new HashMap<>();

    private record Snapshot(Map<Material, Integer> counts, Location location, String kind) {
    }

    public HistoryListener(EchoPlugin plugin) {
        this.plugin = plugin;
    }

    // ---------------------------------------------------------------- blocks

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        Settings s = plugin.settings();
        Block block = event.getBlock();
        if (!s.blockBreak || s.isIgnoredWorld(block.getWorld().getName())) {
            return;
        }
        recordBlock(s, event.getPlayer(), "broke", block);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        Settings s = plugin.settings();
        Block block = event.getBlock();
        if (!s.blockPlace || s.isIgnoredWorld(block.getWorld().getName())) {
            return;
        }
        recordBlock(s, event.getPlayer(), "placed", block);
    }

    private void recordBlock(Settings s, Player player, String action, Block block) {
        Material type = block.getType();
        // Common blocks are only worth recording as part of an aggregated summary.
        if (s.isIgnoredBlock(type) && !plugin.isAggregationEnabled()) {
            return;
        }
        plugin.submit(new HistoryEvent(player.getUniqueId().toString(), player.getName(), action, type.name(), 1,
                block.getWorld().getName(), block.getLocation(), Importance.NORMAL));
    }

    // ---------------------------------------------------- crafting / interaction

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCraft(CraftItemEvent event) {
        Settings s = plugin.settings();
        if (!s.crafting || !(event.getWhoClicked() instanceof Player player)
                || s.isIgnoredWorld(player.getWorld().getName())) {
            return;
        }
        ItemStack result = event.getRecipe().getResult();
        plugin.submit(new HistoryEvent(player.getUniqueId().toString(), player.getName(), "crafted",
                result.getType().name(), Math.max(1, result.getAmount()), player.getWorld().getName(),
                player.getLocation(), Importance.NORMAL));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        Settings s = plugin.settings();
        Block block = event.getClickedBlock();
        if (!s.interactions || block == null || event.getAction() != Action.RIGHT_CLICK_BLOCK
                || event.getHand() != EquipmentSlot.HAND || event.useInteractedBlock() == Event.Result.DENY
                || s.isIgnoredWorld(block.getWorld().getName()) || !isInteractive(block)) {
            return;
        }
        Player player = event.getPlayer();
        plugin.submit(new HistoryEvent(player.getUniqueId().toString(), player.getName(), "used",
                block.getType().name(), 1, block.getWorld().getName(), block.getLocation(), Importance.NORMAL));
    }

    private static boolean isInteractive(Block block) {
        Material type = block.getType();
        return type == Material.LEVER || Tag.BUTTONS.isTagged(type) || block.getBlockData() instanceof Openable;
    }

    // ------------------------------------------------------------- containers

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onContainerOpen(InventoryOpenEvent event) {
        Settings s = plugin.settings();
        if (!(event.getPlayer() instanceof Player player) || (!s.containerTransactions && !s.valuableTransfers)) {
            return;
        }
        Inventory inventory = event.getInventory();
        Location location = inventory.getLocation();
        if (location == null || location.getWorld() == null || !isContainer(inventory)
                || s.isIgnoredWorld(location.getWorld().getName())) {
            return;
        }
        openContainers.put(player.getUniqueId(),
                new Snapshot(count(inventory), location.clone(), inventory.getType().name().toLowerCase(Locale.ROOT)));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onContainerClose(InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player player)) {
            return;
        }
        Snapshot before = openContainers.remove(player.getUniqueId());
        if (before == null) {
            return;
        }
        Settings s = plugin.settings();
        Map<Material, Integer> after = count(event.getInventory());
        Set<Material> materials = EnumSet.noneOf(Material.class);
        materials.addAll(before.counts().keySet());
        materials.addAll(after.keySet());

        for (Material material : materials) {
            int delta = after.getOrDefault(material, 0) - before.counts().getOrDefault(material, 0);
            if (delta == 0 || (!s.containerTransactions && !s.isValuable(material))) {
                continue;
            }
            String action = delta < 0 ? "took" : "stored";
            String detail = delta < 0 ? player.getName() + "'s inventory" : before.kind();
            plugin.record(new HistoryEvent(player.getUniqueId().toString(), player.getName(), action,
                    material.name(), Math.abs(delta), before.location().getWorld().getName(),
                    before.location(), Importance.CRITICAL, detail));
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        openContainers.remove(event.getPlayer().getUniqueId());
    }

    private static boolean isContainer(Inventory inventory) {
        InventoryHolder holder = inventory.getHolder(false);
        return holder instanceof Container || holder instanceof DoubleChest;
    }

    private static Map<Material, Integer> count(Inventory inventory) {
        Map<Material, Integer> counts = new EnumMap<>(Material.class);
        for (ItemStack stack : inventory.getContents()) {
            if (stack != null && !stack.getType().isAir()) {
                counts.merge(stack.getType(), stack.getAmount(), Integer::sum);
            }
        }
        return counts;
    }

    // ------------------------------------------------------- valuable items

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        ItemStack stack = event.getItemDrop().getItemStack();
        recordValuable(event.getPlayer(), "dropped", stack);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player player) {
            recordValuable(player, "picked up", event.getItem().getItemStack());
        }
    }

    private void recordValuable(Player player, String action, ItemStack stack) {
        Settings s = plugin.settings();
        if (!s.valuableTransfers || !s.isValuable(stack.getType())
                || s.isIgnoredWorld(player.getWorld().getName())) {
            return;
        }
        plugin.record(new HistoryEvent(player.getUniqueId().toString(), player.getName(), action,
                stack.getType().name(), stack.getAmount(), player.getWorld().getName(), player.getLocation(),
                Importance.CRITICAL));
    }

    // ----------------------------------------------------------------- deaths

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        Settings s = plugin.settings();
        Player victim = event.getEntity();
        if (!s.playerDeaths || s.isIgnoredWorld(victim.getWorld().getName())) {
            return;
        }
        String world = victim.getWorld().getName();
        Player killer = victim.getKiller();
        if (killer != null) {
            plugin.record(new HistoryEvent(killer.getUniqueId().toString(), killer.getName(),
                    "killed " + victim.getName(), null, 1, world, victim.getLocation(), Importance.CRITICAL));
            return;
        }
        EntityDamageEvent cause = victim.getLastDamageCause();
        String detail = cause == null ? "unknown cause" : readable(cause.getCause().name());
        if (cause instanceof EntityDamageByEntityEvent byEntity) {
            detail += " by " + readable(byEntity.getDamager().getType().name());
        }
        plugin.record(new HistoryEvent(victim.getUniqueId().toString(), victim.getName(), "died", null, 1,
                world, victim.getLocation(), Importance.CRITICAL, detail));
    }

    private static String readable(String enumName) {
        return enumName.toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    // --------------------------------------------------- economy / admin commands

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerCommand(PlayerCommandPreprocessEvent event) {
        Player player = event.getPlayer();
        recordCommand(player.getUniqueId().toString(), player.getName(), player.getWorld().getName(),
                player.getLocation(), event.getMessage());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onConsoleCommand(ServerCommandEvent event) {
        recordCommand(null, "CONSOLE", null, null, event.getCommand());
    }

    private void recordCommand(String uuid, String name, String world, Location location, String raw) {
        Settings s = plugin.settings();
        if (world != null && s.isIgnoredWorld(world)) {
            return;
        }
        String label = commandLabel(raw);
        String action;
        if (s.economy && s.economyCommands.contains(label)) {
            action = "economy command";
        } else if (s.adminActions && s.adminCommands.contains(label)) {
            action = "admin command";
        } else {
            return;
        }
        String text = raw.startsWith("/") ? raw : "/" + raw;
        plugin.record(new HistoryEvent(uuid, name, action, null, 1, world, location, Importance.CRITICAL, text));
    }

    /** "/Minecraft:Ban Steve" -> "ban". */
    static String commandLabel(String raw) {
        String text = raw.startsWith("/") ? raw.substring(1) : raw;
        int space = text.indexOf(' ');
        String label = (space < 0 ? text : text.substring(0, space)).toLowerCase(Locale.ROOT);
        int colon = label.indexOf(':');
        return colon < 0 ? label : label.substring(colon + 1);
    }
}
