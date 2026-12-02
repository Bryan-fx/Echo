package me.bryanfx.echo.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.logging.Logger;

import org.bukkit.Location;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import me.bryanfx.echo.model.HistoryEvent;
import me.bryanfx.echo.model.Importance;

class SqliteDatabaseTest {
    @TempDir
    File dir;

    private SqliteDatabase database;

    @BeforeEach
    void open() throws Exception {
        database = new SqliteDatabase(new File(dir, "test.db"), Logger.getAnonymousLogger());
        database.connect();
    }

    @AfterEach
    void close() {
        database.close();
    }

    private static HistoryEvent event(String player, String action, String material, int x, int y, int z,
                                      Importance importance, Instant when) {
        return new HistoryEvent("uuid-" + player, player, action, material, 1, "world",
                new Location(null, x, y, z), importance, when, 0, null);
    }

    @Test
    void searchFindsPluralMaterialAndRoundTripsFields() throws Exception {
        HistoryEvent stored = new HistoryEvent("u1", "Steve", "took", "DIAMOND", 14, "world",
                new Location(null, 10, 64, -5), Importance.CRITICAL, Instant.now(), 90, "Steve's inventory");
        database.record(stored);

        List<HistoryEvent> found = database.search(SearchQuery.text("diamonds", 10));
        assertEquals(1, found.size());
        HistoryEvent e = found.get(0);
        assertEquals(14, e.amount());
        assertEquals(90, e.durationSeconds());
        assertEquals("Steve's inventory", e.detail());
        assertEquals(10, e.location().getBlockX());
        assertEquals(-5, e.location().getBlockZ());
    }

    @Test
    void wildcardsInSearchAreLiteral() throws Exception {
        database.record(event("Alex", "broke", "STONE", 0, 0, 0, Importance.NORMAL, Instant.now()));
        assertTrue(database.search(SearchQuery.text("%", 10)).isEmpty());
    }

    @Test
    void playerSearchIsCaseInsensitiveAndExact() throws Exception {
        database.record(event("Steve", "broke", "STONE", 0, 0, 0, Importance.NORMAL, Instant.now()));
        database.record(event("Steven", "broke", "STONE", 0, 0, 0, Importance.NORMAL, Instant.now()));
        assertEquals(1, database.search(SearchQuery.player("steve", 10)).size());
    }

    @Test
    void nearSearchRespectsRadiusAndWorld() throws Exception {
        database.record(event("A", "broke", "STONE", 5, 64, 5, Importance.NORMAL, Instant.now()));
        database.record(event("B", "broke", "STONE", 500, 64, 500, Importance.NORMAL, Instant.now()));
        List<HistoryEvent> near = database.search(SearchQuery.near("world", 0, 64, 0, 10, 10));
        assertEquals(1, near.size());
        assertEquals("A", near.get(0).playerName());
        assertTrue(database.search(SearchQuery.near("nether", 0, 64, 0, 10, 10)).isEmpty());
    }

    @Test
    void cleanupHonoursRetentionPerImportance() throws Exception {
        Instant old = Instant.now().minusSeconds(30L * 86400);
        database.record(event("A", "broke", "STONE", 0, 0, 0, Importance.NORMAL, old));
        database.record(event("A", "killed B", null, 0, 0, 0, Importance.CRITICAL, old));
        assertEquals(1, database.cleanup(90, 14));
        assertEquals(1, database.search(SearchQuery.player("A", 10)).size());
        assertEquals(1, database.cleanup(7, 14));
        assertEquals(0, database.cleanup(-1, -1));
    }

    @Test
    void oldSchemaIsMigrated() throws Exception {
        File legacy = new File(dir, "legacy.db");
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + legacy.getPath());
             Statement s = c.createStatement()) {
            s.executeUpdate("CREATE TABLE history (id INTEGER PRIMARY KEY AUTOINCREMENT, player_uuid TEXT, "
                    + "player_name TEXT NOT NULL, action TEXT NOT NULL, material TEXT, amount INTEGER NOT NULL "
                    + "DEFAULT 1, world TEXT, x INTEGER, y INTEGER, z INTEGER, importance TEXT NOT NULL, "
                    + "created_at INTEGER NOT NULL)");
            s.executeUpdate("INSERT INTO history (player_name, action, material, importance, created_at) "
                    + "VALUES ('Old', 'broke', 'DIRT', 'NORMAL', 1000)");
        }
        SqliteDatabase migrated = new SqliteDatabase(legacy, Logger.getAnonymousLogger());
        try {
            migrated.connect();
            List<HistoryEvent> rows = migrated.search(SearchQuery.player("old", 10));
            assertEquals(1, rows.size());
            assertEquals(0, rows.get(0).durationSeconds());
            assertEquals(null, rows.get(0).detail());
            migrated.record(event("New", "placed", "DIRT", 1, 1, 1, Importance.NORMAL, Instant.now()));
            assertNotNull(migrated.search(SearchQuery.player("new", 10)).get(0));
        } finally {
            migrated.close();
        }
    }
}
