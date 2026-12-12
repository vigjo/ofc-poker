package poker.ofc.room;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import poker.ofc.domain.card.Card;
import poker.ofc.domain.game.Placement;
import poker.ofc.domain.game.TurnMove;
import poker.ofc.room.api.PlacementDto;
import poker.ofc.room.api.RoomStateView;
import poker.ofc.room.api.SeatCredentials;
import poker.ofc.room.auth.GuestTokenService;
import poker.ofc.room.persistence.RoomRepository;
import poker.ofc.room.ws.RoomBroadcaster;

import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Application-facing entry point for everything room related. Every
 * mutating call re-persists the room's full snapshot with an optimistic
 * version check and pushes the fresh state to any open WebSocket
 * connections, so a crash between "applied in memory" and "saved" is the
 * only window where a very recent move could be lost - never corrupted or
 * duplicated.
 */
@ApplicationScoped
public class RoomService {

    private final RoomRegistry registry;
    private final RoomRepository repository;
    private final GuestTokenService tokenService;
    private final RoomViewMapper viewMapper;
    private final RoomBroadcaster broadcaster;

    @Inject
    public RoomService(RoomRegistry registry, RoomRepository repository, GuestTokenService tokenService,
                        RoomViewMapper viewMapper, RoomBroadcaster broadcaster) {
        this.registry = registry;
        this.repository = repository;
        this.tokenService = tokenService;
        this.viewMapper = viewMapper;
        this.broadcaster = broadcaster;
    }

    public SeatCredentials createRoom(String hostDisplayName) {
        String roomId = RoomIdGenerator.generate();
        String playerId = UUID.randomUUID().toString();
        Room room = Room.create(roomId, roomId, playerId, hostDisplayName);
        persist(room, 0);
        registry.register(room);
        String token = tokenService.issue(roomId, playerId, hostDisplayName);
        return new SeatCredentials(roomId, room.inviteCode(), playerId, hostDisplayName, token);
    }

    public SeatCredentials createPractice(String name, boolean feedback) {
        String roomId = RoomIdGenerator.generate();
        String owner = UUID.randomUUID().toString();
        Room room = Room.createPractice(roomId, owner, name, UUID.randomUUID().toString(), feedback);
        persist(room, 0);
        registry.register(room);
        return new SeatCredentials(roomId, null, owner, name, tokenService.issue(roomId, owner, name));
    }

    public SeatCredentials joinRoom(String roomId, String displayName) {
        String playerId = UUID.randomUUID().toString();
        String inviteCode = withCurrentRoom(roomId, room -> {
            long before = room.version();
            room.join(playerId, displayName);
            persist(room, before);
            return room.inviteCode();
        });
        broadcaster.broadcastState(roomId);
        String token = tokenService.issue(roomId, playerId, displayName);
        return new SeatCredentials(roomId, inviteCode, playerId, displayName, token);
    }

    public RoomStateView startGame(String roomId, String requesterId) {
        return advanceHand(roomId, requesterId, Room::start);
    }

    public RoomStateView startNextHand(String roomId, String requesterId) {
        return advanceHand(roomId, requesterId, Room::startNextHand);
    }

    private RoomStateView advanceHand(String roomId, String requesterId,
                                      BiConsumer<Room, String> advance) {
        RoomStateView view = withCurrentRoom(roomId, room -> {
            long before = room.version();
            advance.accept(room, requesterId);
            persist(room, before);
            return viewMapper.viewFor(room, requesterId);
        });
        if (!view.practice()) {
            broadcaster.broadcastState(roomId);
        }
        return view;
    }

    public RoomStateView applyMove(String roomId, String playerId, String requestId, List<PlacementDto> placementDtos,
                                    Card discard, String actingId, Long expectedVersion) {
        List<Placement> placements = placementDtos.stream().map(p -> new Placement(p.card(), p.row())).toList();
        MoveResult result = withCurrentRoom(roomId, room -> {
            long before = room.version();
            boolean practice = room.isPractice();
            if (!practice && (actingId != null || expectedVersion != null)) {
                throw new RoomException(RoomErrorCode.ILLEGAL_MOVE, "Practice move fields are only accepted in practice rooms");
            }
            boolean applied = practice
                    ? room.applyPracticeMove(playerId, requestId, expectedVersion, new TurnMove(actingId, placements, discard))
                    : room.applyMove(playerId, requestId, new TurnMove(playerId, placements, discard));
            if (applied) {
                persist(room, before);
            }
            return new MoveResult(viewMapper.viewFor(room, playerId), applied && !practice);
        });
        if (result.broadcast()) {
            broadcaster.broadcastState(roomId);
        }
        return result.view();
    }

    private record MoveResult(RoomStateView view, boolean broadcast) {}

    public RoomStateView getState(String roomId, String playerId) {
        return withCurrentRoom(roomId, room -> viewMapper.viewFor(room, playerId));
    }

    public void markConnected(String roomId, String playerId) {
        withCurrentRoom(roomId, room -> {
            if (room.isPractice()) {
                throw new RoomException(RoomErrorCode.INVALID_TOKEN, "Practice rooms use HTTP for turns");
            }
            long before = room.version();
            room.markReconnected(playerId);
            persist(room, before);
            return null;
        });
    }

    public void markDisconnected(String roomId, String playerId) {
        withCurrentRoom(roomId, room -> {
            long before = room.version();
            room.markDisconnected(playerId);
            persist(room, before);
            if (room.allDisconnected()) {
                registry.remove(room);
            }
            return null;
        });
    }

    public List<RoomEvent> eventsSince(String roomId, long sinceVersion) {
        return registry.get(roomId).eventsSince(sinceVersion);
    }

    private void persist(Room room, long expectedPreviousVersion) {
        try {
            repository.save(RoomSnapshots.toSnapshot(room), expectedPreviousVersion);
        } catch (RuntimeException failure) {
            registry.remove(room);
            throw failure;
        }
    }

    private <T> T withCurrentRoom(String roomId, Function<Room, T> action) {
        // Commit presence and game changes in the same order as their in-memory versions.
        while (true) {
            Room room = registry.get(roomId);
            synchronized (room) {
                if (registry.isCurrent(room)) {
                    return action.apply(room);
                }
            }
        }
    }
}
