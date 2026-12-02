package me.bryanfx.echo.database;

import java.io.File;
import java.sql.SQLException;

import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

public final class Databases {
    private Databases() {
    }

    public static Database create(JavaPlugin plugin) throws SQLException {
        FileConfiguration config = plugin.getConfig();
        String type = config.getString("database.type", "sqlite");
        if ("sqlite".equalsIgnoreCase(type)) {
            File file = new File(plugin.getDataFolder(), config.getString("database.sqlite.file", "echo.db"));
            return new SqliteDatabase(file, plugin.getLogger());
        }
        if ("mysql".equalsIgnoreCase(type) || "mariadb".equalsIgnoreCase(type)) {
            return new MySqlDatabase(
                    config.getString("database.mysql.host", "localhost"),
                    config.getInt("database.mysql.port", 3306),
                    config.getString("database.mysql.name", "echo"),
                    config.getString("database.mysql.user", "root"),
                    config.getString("database.mysql.password", ""),
                    config.getInt("database.mysql.pool-size", 10));
        }
        throw new SQLException("Unsupported database type '" + type + "'. Use 'sqlite' or 'mysql'.");
    }
}
