package me.bryanfx.echo.database;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Single shared connection, serialized with a lock. Plenty for SQLite's one-writer model. */
public final class SqliteDatabase extends AbstractSqlDatabase {
    private final File file;
    private final Logger logger;
    private final Object lock = new Object();
    private Connection connection;

    public SqliteDatabase(File file, Logger logger) {
        this.file = file;
        this.logger = logger;
    }

    @Override
    public void connect() throws SQLException {
        synchronized (lock) {
            if (connection != null && !connection.isClosed()) {
                return;
            }
            try {
                Class.forName("org.sqlite.JDBC");
            } catch (ClassNotFoundException exception) {
                throw new SQLException("SQLite driver is not available", exception);
            }
            File parent = file.getAbsoluteFile().getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                throw new SQLException("Unable to create database directory: " + parent);
            }
            connection = DriverManager.getConnection("jdbc:sqlite:" + file.getPath());
            try (Statement statement = connection.createStatement()) {
                statement.execute("PRAGMA journal_mode=WAL");
                statement.execute("PRAGMA synchronous=NORMAL");
            }
        }
        initSchema();
    }

    @Override
    protected <T> T withConnection(SqlWork<T> work) throws SQLException {
        synchronized (lock) {
            if (connection == null || connection.isClosed()) {
                throw new SQLException("Database is not connected");
            }
            return work.run(connection);
        }
    }

    @Override
    protected String createTableSql() {
        return """
                CREATE TABLE IF NOT EXISTS history (
                  id INTEGER PRIMARY KEY AUTOINCREMENT,
                  player_uuid TEXT,
                  player_name TEXT NOT NULL,
                  action TEXT NOT NULL,
                  material TEXT,
                  amount INTEGER NOT NULL DEFAULT 1,
                  world TEXT,
                  x INTEGER,
                  y INTEGER,
                  z INTEGER,
                  importance TEXT NOT NULL,
                  created_at INTEGER NOT NULL,
                  duration INTEGER NOT NULL DEFAULT 0,
                  detail TEXT
                )
                """;
    }

    @Override
    protected void createIndexes(Statement statement) throws SQLException {
        statement.executeUpdate("CREATE INDEX IF NOT EXISTS idx_history_created_at ON history(created_at)");
        statement.executeUpdate("CREATE INDEX IF NOT EXISTS idx_history_player ON history(player_name)");
        statement.executeUpdate("CREATE INDEX IF NOT EXISTS idx_history_location ON history(world, x, z, y)");
        statement.executeUpdate("DROP INDEX IF EXISTS idx_history_search");
    }

    @Override
    public void close() {
        synchronized (lock) {
            if (connection != null) {
                try {
                    connection.close();
                } catch (SQLException exception) {
                    logger.log(Level.WARNING, "Could not close database", exception);
                }
                connection = null;
            }
        }
    }
}
