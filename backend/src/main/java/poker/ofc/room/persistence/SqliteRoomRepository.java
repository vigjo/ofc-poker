package poker.ofc.room.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import poker.ofc.room.RoomException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.time.Instant;
import java.util.Optional;
import static poker.ofc.room.RoomErrorCode.VERSION_CONFLICT;

@ApplicationScoped
public class SqliteRoomRepository {
    private final String url;
    private final ObjectMapper mapper;
    private final long ttlSeconds;

    @Inject
    public SqliteRoomRepository(ObjectMapper mapper, @ConfigProperty(name = "ofc.sqlite.path") String path,
                                @ConfigProperty(name = "ofc.room.abandoned-ttl-hours") long ttlHours) {
        this.mapper = mapper;
        this.ttlSeconds = ttlHours * 3600;
        try {
            Path file = Path.of(path).toAbsolutePath();
            Files.createDirectories(file.getParent());
            url = "jdbc:sqlite:" + file;
            try (Connection c = connect(); Statement s = c.createStatement()) {
                s.execute("PRAGMA journal_mode=WAL");
                s.execute("CREATE TABLE IF NOT EXISTS rooms (room_id TEXT PRIMARY KEY, version INTEGER NOT NULL, state_json TEXT NOT NULL, expires_at INTEGER NOT NULL)");
                s.execute("CREATE INDEX IF NOT EXISTS rooms_expiry ON rooms(expires_at)");
            }
        } catch (Exception e) { throw new IllegalStateException("Cannot initialize SQLite", e); }
    }

    private Connection connect() throws SQLException {
        Connection c = DriverManager.getConnection(url);
        try (Statement s = c.createStatement()) { s.execute("PRAGMA busy_timeout=5000"); }
        return c;
    }

    public void save(RoomSnapshot snapshot, long previous) {
        String sql = previous == 0
            ? "INSERT INTO rooms(room_id, version, state_json, expires_at) VALUES(?,?,?,?) ON CONFLICT(room_id) DO NOTHING"
            : "UPDATE rooms SET version=?, state_json=?, expires_at=? WHERE room_id=? AND version=?";
        try (Connection c = connect(); PreparedStatement s = c.prepareStatement(sql)) {
            String json = mapper.writeValueAsString(snapshot);
            long expiry = snapshot.lastActivityAt().getEpochSecond() + ttlSeconds;
            if (previous == 0) {
                s.setString(1, snapshot.roomId()); s.setLong(2, snapshot.version()); s.setString(3, json); s.setLong(4, expiry);
            } else {
                s.setLong(1, snapshot.version()); s.setString(2, json); s.setLong(3, expiry); s.setString(4, snapshot.roomId()); s.setLong(5, previous);
            }
            if (s.executeUpdate() != 1) throw new RoomException(VERSION_CONFLICT, "Room " + snapshot.roomId() + " was updated concurrently; expected version " + previous);
            if (Math.random() < 0.01) {
                try (PreparedStatement cleanup = c.prepareStatement("DELETE FROM rooms WHERE expires_at < ?")) {
                    cleanup.setLong(1, Instant.now().getEpochSecond()); cleanup.executeUpdate();
                } catch (SQLException ignored) { /* Cleanup must not invalidate a committed move. */ }
            }
        } catch (RoomException e) { throw e; }
        catch (Exception e) { throw new IllegalStateException("Failed to save room " + snapshot.roomId(), e); }
    }

    public Optional<RoomSnapshot> load(String id) {
        try (Connection c = connect(); PreparedStatement s = c.prepareStatement("SELECT state_json FROM rooms WHERE room_id=?")) {
            s.setString(1, id);
            try (ResultSet rows = s.executeQuery()) {
                return rows.next() ? Optional.of(mapper.readValue(rows.getString(1), RoomSnapshot.class)) : Optional.empty();
            }
        } catch (Exception e) { throw new IllegalStateException("Failed to load room " + id, e); }
    }

    public boolean healthy() {
        try (Connection c = connect(); Statement s = c.createStatement(); ResultSet ignored = s.executeQuery("SELECT 1 FROM rooms LIMIT 1")) { return true; }
        catch (SQLException e) { return false; }
    }
}
