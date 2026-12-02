package me.bryanfx.echo.database;

import java.sql.Connection;
import java.sql.SQLException;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

/** MySQL / MariaDB backend using a HikariCP pool and the MariaDB driver. */
public final class MySqlDatabase extends AbstractSqlDatabase {
    private final String host;
    private final int port;
    private final String database;
    private final String user;
    private final String password;
    private final int poolSize;
    private HikariDataSource dataSource;

    public MySqlDatabase(String host, int port, String database, String user, String password, int poolSize) {
        this.host = host;
        this.port = port;
        this.database = database;
        this.user = user;
        this.password = password;
        this.poolSize = Math.max(1, poolSize);
    }

    @Override
    public synchronized void connect() throws SQLException {
        if (dataSource != null && !dataSource.isClosed()) {
            return;
        }
        HikariConfig config = new HikariConfig();
        config.setPoolName("Echo-Pool");
        config.setDriverClassName("org.mariadb.jdbc.Driver");
        config.setJdbcUrl("jdbc:mariadb://" + host + ":" + port + "/" + database);
        config.setUsername(user);
        config.setPassword(password);
        config.setMaximumPoolSize(poolSize);
        config.setMinimumIdle(Math.min(2, poolSize));
        config.setConnectionTimeout(10_000);
        try {
            dataSource = new HikariDataSource(config);
        } catch (RuntimeException exception) {
            throw new SQLException("Could not connect to MySQL/MariaDB: " + exception.getMessage(), exception);
        }
        initSchema();
    }

    @Override
    protected <T> T withConnection(SqlWork<T> work) throws SQLException {
        HikariDataSource source = dataSource;
        if (source == null || source.isClosed()) {
            throw new SQLException("Database is not connected");
        }
        try (Connection connection = source.getConnection()) {
            return work.run(connection);
        }
    }

    @Override
    protected String createTableSql() {
        return """
                CREATE TABLE IF NOT EXISTS history (
                  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
                  player_uuid VARCHAR(36),
                  player_name VARCHAR(32) NOT NULL,
                  action VARCHAR(64) NOT NULL,
                  material VARCHAR(64),
                  amount INT NOT NULL DEFAULT 1,
                  world VARCHAR(64),
                  x INT,
                  y INT,
                  z INT,
                  importance VARCHAR(16) NOT NULL,
                  created_at BIGINT NOT NULL,
                  duration INT NOT NULL DEFAULT 0,
                  detail VARCHAR(255),
                  INDEX idx_history_created_at (created_at),
                  INDEX idx_history_player (player_name),
                  INDEX idx_history_location (world, x, z, y)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                """;
    }

    @Override
    public synchronized void close() {
        if (dataSource != null) {
            dataSource.close();
            dataSource = null;
        }
    }
}
