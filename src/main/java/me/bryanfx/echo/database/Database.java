package me.bryanfx.echo.database;

import java.sql.SQLException;
import java.util.Collection;
import java.util.List;

import me.bryanfx.echo.model.HistoryEvent;

/** Storage backend for Echo history. Implementations: SQLite and MySQL/MariaDB. */
public interface Database extends AutoCloseable {

    void connect() throws SQLException;

    void recordAll(Collection<HistoryEvent> events) throws SQLException;

    default void record(HistoryEvent event) throws SQLException {
        recordAll(List.of(event));
    }

    List<HistoryEvent> search(SearchQuery query) throws SQLException;

    /** Deletes expired rows. A retention value of 0 or less keeps that level forever. */
    int cleanup(int criticalDays, int normalDays) throws SQLException;

    @Override
    void close();
}
