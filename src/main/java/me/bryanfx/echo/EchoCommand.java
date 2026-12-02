package me.bryanfx.echo;

import java.sql.SQLException;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import me.bryanfx.echo.database.SearchQuery;
import me.bryanfx.echo.model.HistoryEvent;
import me.bryanfx.echo.model.Importance;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

public final class EchoCommand implements CommandExecutor, TabCompleter {
    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("MMM d, h:mm a").withZone(ZoneId.systemDefault());

    private final EchoPlugin plugin;

    public EchoCommand(EchoPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            help(sender, label);
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "search" -> search(sender, label, args);
            case "player" -> player(sender, label, args);
            case "near" -> near(sender, args);
            case "reload" -> reload(sender);
            default -> send(sender, "Unknown subcommand. Use /" + label + " help.", NamedTextColor.RED);
        }
        return true;
    }

    private void help(CommandSender sender, String label) {
        send(sender, "Echo " + plugin.getPluginMeta().getVersion(), NamedTextColor.AQUA);
        send(sender, "/" + label + " search <query>  - search items, players and actions", NamedTextColor.GRAY);
        send(sender, "/" + label + " player <name>   - recent activity of a player", NamedTextColor.GRAY);
        send(sender, "/" + label + " near [radius]   - history around you", NamedTextColor.GRAY);
        if (sender.hasPermission("echo.reload")) {
            send(sender, "/" + label + " reload          - reload config.yml", NamedTextColor.GRAY);
        }
    }

    private void search(CommandSender sender, String label, String[] args) {
        if (args.length < 2) {
            send(sender, "Usage: /" + label + " search <query>", NamedTextColor.RED);
            return;
        }
        String query = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
        runSearch(sender, "\"" + query + "\"", SearchQuery.text(query, plugin.settings().maxResults));
    }

    private void player(CommandSender sender, String label, String[] args) {
        if (args.length < 2) {
            send(sender, "Usage: /" + label + " player <name>", NamedTextColor.RED);
            return;
        }
        runSearch(sender, args[1], SearchQuery.player(args[1], plugin.settings().maxResults));
    }

    private void near(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            send(sender, "Only players can search near their location.", NamedTextColor.RED);
            return;
        }
        Settings settings = plugin.settings();
        int radius = settings.defaultRadius;
        if (args.length >= 2) {
            try {
                radius = Integer.parseInt(args[1]);
            } catch (NumberFormatException exception) {
                send(sender, "Radius must be a whole number.", NamedTextColor.RED);
                return;
            }
        }
        radius = Math.max(1, Math.min(radius, settings.maxRadius));
        Location at = player.getLocation();
        runSearch(sender, "within " + radius + " blocks", SearchQuery.near(at.getWorld().getName(),
                at.getBlockX(), at.getBlockY(), at.getBlockZ(), radius, settings.maxResults));
    }

    private void reload(CommandSender sender) {
        if (!sender.hasPermission("echo.reload")) {
            send(sender, "You do not have permission to do that.", NamedTextColor.RED);
            return;
        }
        plugin.reloadEcho();
        send(sender, "Echo configuration reloaded. Database and flush-interval changes need a restart.",
                NamedTextColor.GREEN);
    }

    private void runSearch(CommandSender sender, String title, SearchQuery query) {
        send(sender, "Searching Echo history...", NamedTextColor.GRAY);
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                List<HistoryEvent> events = plugin.getDatabase().search(query);
                plugin.runSync(() -> sendResults(sender, title, events));
            } catch (SQLException exception) {
                plugin.getLogger().log(Level.WARNING, "Could not search history", exception);
                plugin.runSync(() -> send(sender, "Echo could not search its database.", NamedTextColor.RED));
            }
        });
    }

    private void sendResults(CommandSender sender, String title, List<HistoryEvent> events) {
        if (events.isEmpty()) {
            send(sender, "No history found for " + title + ".", NamedTextColor.YELLOW);
            return;
        }
        send(sender, "Echo history for " + title + " (" + events.size() + "):", NamedTextColor.AQUA);
        for (HistoryEvent event : events) {
            sender.sendMessage(formatLine(event));
        }
    }

    private static Component formatLine(HistoryEvent event) {
        Component line = Component.text("- ", NamedTextColor.DARK_GRAY)
                .append(Component.text(event.playerName(), NamedTextColor.WHITE))
                .append(Component.text(" " + event.action(), NamedTextColor.GRAY));

        if (event.material() != null) {
            String amount = event.amount() > 1 ? " x" + event.amount() : "";
            line = line.append(Component.text(" " + pretty(event.material()) + amount, NamedTextColor.AQUA));
        }
        if (event.detail() != null && !event.detail().isBlank()) {
            line = line.append(Component.text(" -> " + event.detail(), NamedTextColor.GRAY));
        }
        if (event.durationSeconds() >= 60) {
            line = line.append(Component.text(" over " + (event.durationSeconds() / 60) + " min",
                    NamedTextColor.GRAY));
        } else if (event.durationSeconds() > 0) {
            line = line.append(Component.text(" over " + event.durationSeconds() + "s", NamedTextColor.GRAY));
        }
        if (event.world() != null) {
            String where = " @ " + event.world();
            if (event.location() != null) {
                where += " " + event.location().getBlockX() + ", " + event.location().getBlockY()
                        + ", " + event.location().getBlockZ();
            }
            line = line.append(Component.text(where, NamedTextColor.DARK_AQUA));
        }
        line = line.append(Component.text(" - " + TIME_FORMAT.format(event.createdAt()), NamedTextColor.DARK_GRAY));
        if (event.importance() == Importance.CRITICAL) {
            line = line.append(Component.text(" [critical]", NamedTextColor.RED));
        }
        return line;
    }

    private static String pretty(String material) {
        return material.toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    private static void send(CommandSender sender, String text, NamedTextColor color) {
        sender.sendMessage(Component.text(text, color));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            List<String> options = new ArrayList<>(List.of("search", "player", "near", "help"));
            if (sender.hasPermission("echo.reload")) {
                options.add("reload");
            }
            return filter(options, args[0]);
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("player")) {
            return filter(Bukkit.getOnlinePlayers().stream().map(Player::getName).toList(), args[1]);
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("near")) {
            return filter(List.of("5", "10", "25", "50"), args[1]);
        }
        return List.of();
    }

    private static List<String> filter(List<String> options, String prefix) {
        String lower = prefix.toLowerCase(Locale.ROOT);
        return options.stream().filter(option -> option.toLowerCase(Locale.ROOT).startsWith(lower)).toList();
    }
}
