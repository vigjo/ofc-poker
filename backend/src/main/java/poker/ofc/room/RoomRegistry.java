package poker.ofc.room;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import poker.ofc.room.persistence.RoomRepository;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Holds the active, in-memory {@link Room} instances for this API process.
 * On a cache miss - most commonly right after a deploy/restart - the room is
 * hydrated from its last persisted DynamoDB snapshot instead of being
 * reported missing, which is how a single-task deployment survives restarts
 * without losing in-progress games.
 */
@ApplicationScoped
public class RoomRegistry {

    private final ConcurrentMap<String, Room> activeRooms = new ConcurrentHashMap<>();
    private final RoomRepository repository;

    @Inject
    public RoomRegistry(RoomRepository repository) {
        this.repository = repository;
    }

    public void register(Room room) {
        activeRooms.put(room.roomId(), room);
    }

    public Room get(String roomId) {
        return activeRooms.computeIfAbsent(roomId, id -> repository.load(id)
                .map(RoomSnapshots::fromSnapshot)
                .orElseThrow(() -> new RoomException(RoomErrorCode.ROOM_NOT_FOUND, "No room found with id " + id)));
    }

    public void remove(String roomId) {
        activeRooms.remove(roomId);
    }

    boolean isCurrent(Room room) {
        return activeRooms.get(room.roomId()) == room;
    }

    void remove(Room room) {
        activeRooms.remove(room.roomId(), room);
    }
}
