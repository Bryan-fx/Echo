package me.bryanfx.echo;

import java.sql.SQLException;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

import org.bukkit.Location;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

import me.bryanfx.echo.aggregation.AggregationManager;
import me.bryanfx.echo.database.Database;
import me.bryanfx.echo.database.Databases;
import me.bryanfx.echo.model.HistoryEvent;
import me.bryanfx.echo.model.Importance;

public class EchoPlugin extends JavaPlugin {

    private Database database;
    private ExecutorService writer;
    private volatile Settings settings;
    private volatile AggregationManager aggregation;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        settings = Settings.load(getConfig(), getLogger());
        aggregation = createAggregation();

        writer = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "Echo-Writer");
            thread.setDaemon(true);
            return thread;
        });

        try {
            database = Databases.create(this);
            database.connect();
        } catch (SQLException | RuntimeException | LinkageError exception) {
            getLogger().log(Level.SEVERE, "Could not connect to the database", exception);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        getServer().getPluginManager().registerEvents(new HistoryListener(this), this);

        PluginCommand command = getCommand("echo");
        if (command != null) {
            EchoCommand handler = new EchoCommand(this);
            command.setExecutor(handler);
            command.setTabCompleter(handler);
        }

        scheduleFlush();
        scheduleCleanup();
        getLogger().info("Echo enabled. The server now remembers.");
    }

    @Override
    public void onDisable() {
        AggregationManager current = aggregation;
        if (current != null) {
            recordAll(current.drain(true));
        }
        if (writer != null) {
            writer.shutdown();
            try {
                if (!writer.awaitTermination(15, TimeUnit.SECONDS)) {
                    getLogger().warning("Timed out waiting for pending history writes.");
                }
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        }
        if (database != null) {
            database.close();
        }
        getLogger().info("Echo disabled.");
    }

    public Database getDatabase() {
        return database;
    }

    public Settings settings() {
        return settings;
    }

    public boolean isAggregationEnabled() {
        return aggregation.isEnabled();
    }

    /** Reloads config.yml. Database and flush-interval changes need a restart. */
    public void reloadEcho() {
        reloadConfig();
        settings = Settings.load(getConfig(), getLogger());
        AggregationManager old = aggregation;
        aggregation = createAggregation();
        recordAll(old.drain(true));
    }

    /** Records a normal event, merging it with similar recent ones when aggregation is on. */
    public void submit(HistoryEvent event) {
        AggregationManager current = aggregation;
        if (current.isEnabled()) {
            current.add(event);
        } else {
            record(event);
        }
    }

    /** Records an event immediately (no aggregation). */
    public void record(HistoryEvent event) {
        recordAll(List.of(event));
    }

    /**
     * Public hook for economy plugins: records a critical economy transaction.
     *
     * @param description e.g. "paid Alex $250"
     */
    public void recordEconomy(String playerUuid, String playerName, String description, Location location) {
        record(new HistoryEvent(playerUuid, playerName, "economy transaction", null, 1,
                location == null || location.getWorld() == null ? null : location.getWorld().getName(),
                location, Importance.CRITICAL, description));
    }

    /** Runs a callback on the main thread if the plugin is still enabled. */
    public void runSync(Runnable task) {
        if (isEnabled()) {
            getServer().getScheduler().runTask(this, task);
        }
    }

    private void recordAll(Collection<HistoryEvent> events) {
        if (events.isEmpty() || writer == null) {
            return;
        }
        List<HistoryEvent> batch = List.copyOf(events);
        try {
            writer.execute(() -> {
                try {
                    database.recordAll(batch);
                } catch (SQLException exception) {
                    getLogger().log(Level.WARNING, "Could not record " + batch.size() + " history event(s)", exception);
                }
            });
        } catch (RejectedExecutionException ignored) {
            // Shutting down; nothing more can be written.
        }
    }

    private AggregationManager createAggregation() {
        return new AggregationManager(
                getConfig().getBoolean("aggregation.enabled", true),
                getConfig().getLong("aggregation.window-seconds", 180),
                getConfig().getLong("aggregation.flush-interval-seconds", 10),
                getConfig().getDouble("aggregation.max-distance-blocks", 16));
    }

    private void scheduleFlush() {
        long seconds = Math.max(1, getConfig().getLong("aggregation.flush-interval-seconds", 10));
        long ticks = seconds * 20L;
        getServer().getScheduler().runTaskTimerAsynchronously(this,
                () -> recordAll(aggregation.drain(false)), ticks, ticks);
    }

    private void scheduleCleanup() {
        long intervalMinutes = Math.max(1, getConfig().getLong("retention.cleanup-interval-minutes", 60));
        long ticks = intervalMinutes * 60L * 20L;
        getServer().getScheduler().runTaskTimerAsynchronously(this, () -> {
            try {
                int deleted = database.cleanup(getConfig().getInt("retention.critical-days", 90),
                        getConfig().getInt("retention.normal-days", 14));
                if (deleted > 0) {
                    getLogger().log(Level.INFO, "Removed {0} expired history events.", deleted);
                }
            } catch (SQLException exception) {
                getLogger().log(Level.WARNING, "Could not clean up history", exception);
            }
        }, ticks, ticks);
    }
}
