package me.bryanfx.echo.database;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.bukkit.Location;

import me.bryanfx.echo.model.HistoryEvent;
import me.bryanfx.echo.model.Importance;

/** SQL shared by every backend. Subclasses supply connections and dialect-specific schema. */
abstract class AbstractSqlDatabase implements Database {

    @FunctionalInterface
    protected interface SqlWork<T> {
        T run(Connection connection) throws SQLException;
    }

    private static final String COLUMNS =
            "player_uuid, player_name, action, material, amount, world, x, y, z, importance, created_at, duration, detail";

    private static final String INSERT_SQL =
            "INSERT INTO history (" + COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

    protected abstract <T> T withConnection(SqlWork<T> work) throws SQLException;

    protected abstract String createTableSql();

    /** Hook for backends that create indexes separately from the table. */
    protected void createIndexes(Statement statement) throws SQLException {
    }

    protected final void initSchema() throws SQLException {
        withConnection(connection -> {
            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate(createTableSql());
            }
            migrate(connection);
            try (Statement statement = connection.createStatement()) {
                createIndexes(statement);
            }
            return null;
        });
    }

    /** Adds columns introduced after the first release to existing databases. */
    private void migrate(Connection connection) throws SQLException {
        Set<String> columns = new HashSet<>();
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT * FROM history WHERE 1 = 0")) {
            ResultSetMetaData meta = result.getMetaData();
            for (int i = 1; i <= meta.getColumnCount(); i++) {
                columns.add(meta.getColumnLabel(i).toLowerCase(Locale.ROOT));
            }
        }
        try (Statement statement = connection.createStatement()) {
            if (!columns.contains("duration")) {
                statement.executeUpdate("ALTER TABLE history ADD COLUMN duration INTEGER NOT NULL DEFAULT 0");
            }
            if (!columns.contains("detail")) {
                statement.executeUpdate("ALTER TABLE history ADD COLUMN detail VARCHAR(255)");
            }
        }
    }

    @Override
    public void recordAll(Collection<HistoryEvent> events) throws SQLException {
        if (events.isEmpty()) {
            return;
        }
        withConnection(connection -> {
            boolean autoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try (PreparedStatement statement = connection.prepareStatement(INSERT_SQL)) {
                for (HistoryEvent event : events) {
                    bind(statement, event);
                    statement.addBatch();
                }
                statement.executeBatch();
                connection.commit();
            } catch (SQLException exception) {
                connection.rollback();
                throw exception;
            } finally {
                connection.setAutoCommit(autoCommit);
            }
            return null;
        });
    }

    private static void bind(PreparedStatement statement, HistoryEvent event) throws SQLException {
        statement.setString(1, event.playerUuid());
        statement.setString(2, cut(event.playerName(), 32));
        statement.setString(3, cut(event.action(), 64));
        statement.setString(4, cut(event.material(), 64));
        statement.setInt(5, event.amount());
        statement.setString(6, cut(event.world(), 64));
        Location location = event.location();
        if (location == null) {
            statement.setNull(7, Types.INTEGER);
            statement.setNull(8, Types.INTEGER);
            statement.setNull(9, Types.INTEGER);
        } else {
            statement.setInt(7, location.getBlockX());
            statement.setInt(8, location.getBlockY());
            statement.setInt(9, location.getBlockZ());
        }
        statement.setString(10, event.importance().name());
        statement.setLong(11, event.createdAt().getEpochSecond());
        statement.setInt(12, event.durationSeconds());
        statement.setString(13, cut(event.detail(), 255));
    }

    private static String cut(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }

    @Override
    public List<HistoryEvent> search(SearchQuery query) throws SQLException {
        StringBuilder sql = new StringBuilder("SELECT " + COLUMNS + " FROM history WHERE ");
        List<Object> params = new ArrayList<>();

        switch (query.mode()) {
            case TEXT -> {
                List<String> variants = SearchQuery.variants(query.text());
                sql.append('(');
                for (int i = 0; i < variants.size(); i++) {
                    if (i > 0) {
                        sql.append(" OR ");
                    }
                    sql.append("player_name LIKE ? ESCAPE '!' OR action LIKE ? ESCAPE '!' "
                            + "OR material LIKE ? ESCAPE '!' OR detail LIKE ? ESCAPE '!'");
                    String pattern = "%" + SearchQuery.escapeLike(variants.get(i)) + "%";
                    for (int j = 0; j < 4; j++) {
                        params.add(pattern);
                    }
                }
                sql.append(')');
            }
            case PLAYER -> {
                sql.append("LOWER(player_name) = ?");
                params.add(query.text().trim().toLowerCase(Locale.ROOT));
            }
            case NEAR -> {
                sql.append("world = ? AND x BETWEEN ? AND ? AND y BETWEEN ? AND ? AND z BETWEEN ? AND ?");
                params.add(query.world());
                params.add(query.x() - query.radius());
                params.add(query.x() + query.radius());
                params.add(query.y() - query.radius());
                params.add(query.y() + query.radius());
                params.add(query.z() - query.radius());
                params.add(query.z() + query.radius());
            }
        }
        sql.append(" ORDER BY created_at DESC, id DESC LIMIT ?");
        params.add(Math.max(1, query.limit()));

        return withConnection(connection -> {
            List<HistoryEvent> events = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement(sql.toString())) {
                int index = 1;
                for (Object param : params) {
                    statement.setObject(index++, param);
                }
                try (ResultSet result = statement.executeQuery()) {
                    while (result.next()) {
                        events.add(map(result));
                    }
                }
            }
            return events;
        });
    }

    private static HistoryEvent map(ResultSet result) throws SQLException {
        Integer x = nullableInt(result, 7);
        Integer y = nullableInt(result, 8);
        Integer z = nullableInt(result, 9);
        Location location = x == null || y == null || z == null ? null : new Location(null, x, y, z);
        return new HistoryEvent(result.getString(1), result.getString(2), result.getString(3),
                result.getString(4), result.getInt(5), result.getString(6), location,
                Importance.valueOf(result.getString(10)), Instant.ofEpochSecond(result.getLong(11)),
                result.getInt(12), result.getString(13));
    }

    private static Integer nullableInt(ResultSet result, int column) throws SQLException {
        int value = result.getInt(column);
        return result.wasNull() ? null : value;
    }

    @Override
    public int cleanup(int criticalDays, int normalDays) throws SQLException {
        long now = Instant.now().getEpochSecond();
        return withConnection(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "DELETE FROM history WHERE (importance = 'CRITICAL' AND ? > 0 AND created_at < ?) "
                            + "OR (importance = 'NORMAL' AND ? > 0 AND created_at < ?)")) {
                statement.setInt(1, criticalDays);
                statement.setLong(2, now - criticalDays * 86400L);
                statement.setInt(3, normalDays);
                statement.setLong(4, now - normalDays * 86400L);
                return statement.executeUpdate();
            }
        });
    }
}
