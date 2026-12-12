package poker.ofc.room.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import poker.ofc.room.RoomErrorCode;
import poker.ofc.room.RoomException;
import poker.ofc.room.RoomStatus;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import static org.junit.jupiter.api.Assertions.*;

class SqliteRoomRepositoryTest {
    @TempDir Path directory;

    private RoomSnapshot snapshot(long version) {
        Instant now = Instant.now();
        return new RoomSnapshot("ABC123", "ABC123", version, RoomStatus.WAITING,
                List.of(), null, null, Set.of(), Map.of(), now, now, null);
    }

    @Test
    void persistsAcrossReopenAndRejectsCompetingWrites() throws Exception {
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        String path = directory.resolve("rooms.db").toString();
        SqliteRoomRepository repository = new SqliteRoomRepository(mapper, path, 24);
        repository.save(snapshot(1), 0);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var a = executor.submit(() -> save(repository));
            var b = executor.submit(() -> save(repository));
            assertNotEquals(a.get(), b.get());
        } finally { executor.shutdownNow(); }
        var reopened = new SqliteRoomRepository(mapper, path, 24);
        assertEquals(2, reopened.load("ABC123").orElseThrow().version());
        assertTrue(reopened.healthy());
        assertTrue(reopened.load("missing").isEmpty());
    }

    private boolean save(SqliteRoomRepository repository) {
        try { repository.save(snapshot(2), 1); return true; }
        catch (RoomException e) { assertEquals(RoomErrorCode.VERSION_CONFLICT, e.code()); return false; }
    }
}
