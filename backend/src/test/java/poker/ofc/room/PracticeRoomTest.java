package poker.ofc.room;

import org.junit.jupiter.api.Test;
import poker.ofc.domain.board.Board;
import poker.ofc.domain.board.Row;
import poker.ofc.domain.card.Card;
import poker.ofc.domain.game.PineappleHand;
import poker.ofc.domain.game.Placement;
import poker.ofc.domain.game.PlayerBoard;
import poker.ofc.domain.game.Street;
import poker.ofc.domain.game.TurnMove;
import poker.ofc.room.persistence.PracticeSnapshot;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PracticeRoomTest {
    private static final String OWNER = "owner";
    private static final String SECOND = "second";
    private final RoomViewMapper views = new RoomViewMapper();

    @Test
    void handsOffSeatsAndReleasesOnlyDecisionTimeReviewAfterScoring() {
        Room room = Room.createPractice("PRACT1", OWNER, "Seat 1", SECOND, true);
        assertThrows(RoomException.class, () -> room.join("guest", "Guest"));
        assertThrows(RoomException.class, () -> views.viewFor(room, SECOND));
        room.start(OWNER);
        var opening = views.viewFor(room, OWNER);
        assertEquals(OWNER, opening.currentActor());
        assertEquals(5, opening.players().getFirst().pendingCards().size());
        assertNull(opening.players().getLast().pendingCards());
        var first = move(room);
        long before = room.version();
        assertTrue(room.applyPracticeMove(OWNER, "opening", before, first));
        assertFalse(room.applyPracticeMove(OWNER, "opening", before, first));
        assertEquals(SECOND, views.viewFor(room, OWNER).currentActor());
        assertEquals(RoomErrorCode.VERSION_CONFLICT, assertThrows(RoomException.class,
                () -> room.applyPracticeMove(OWNER, "stale", before, move(room))).code());

        while (room.status() == RoomStatus.IN_PROGRESS) {
            assertTrue(views.viewFor(room, OWNER).practiceReview().isEmpty());
            play(room);
        }
        var review = views.viewFor(room, OWNER).practiceReview();
        assertEquals(List.of(OWNER, SECOND), review.stream().map(d -> d.playerId()).toList());
        assertEquals(11, count(review.getFirst().opponent()));
        assertEquals(13, count(review.getLast().opponent()));
        assertTrue(review.stream().allMatch(decision -> decision.discards().size() == 3 && decision.draw().size() == 3));

        Room restored = RoomSnapshots.fromSnapshot(RoomSnapshots.toSnapshot(room));
        assertEquals(review, views.viewFor(restored, OWNER).practiceReview());
        restored.startNextHand(OWNER);
        assertTrue(views.viewFor(restored, OWNER).practiceReview().isEmpty());
    }

    @Test
    void keepsFeedbackDisabledAcrossHandsAndRestarts() {
        Room created = Room.createPractice("PRACT1", OWNER, "Seat 1", SECOND, false);
        created.start(OWNER);
        Room room = RoomSnapshots.fromSnapshot(RoomSnapshots.toSnapshot(created));
        while (room.status() == RoomStatus.IN_PROGRESS) play(room);
        assertFalse(views.viewFor(room, OWNER).solverFeedback());
        assertTrue(views.viewFor(room, OWNER).practiceReview().isEmpty());
        room.startNextHand(OWNER);
        assertFalse(views.viewFor(room, OWNER).solverFeedback());
    }

    @Test
    void handlesMixedAndDoubleFantasylandUsingSeatOrder() {
        var fantasy = new PlayerBoard(SECOND, true, new Board(),
                cards("As Ks Qs Js Ts 9c 9d 9h 9s 2c Ac Ad 3d"));
        var ordinary = new PlayerBoard(OWNER, false, Board.restore(cards("Qh Qd"), cards("8c 8d 8s 4h"),
                cards("2s 3s 4s 5s 6s")), cards("Ah 5c 8h"));
        Room mixed = restored(ordinary, fantasy, Street.STREET_4, List.of(OWNER));
        assertEquals(SECOND, mixed.practiceActor());
        play(mixed);
        assertEquals(OWNER, mixed.practiceActor());
        assertTrue(views.viewFor(mixed, OWNER).practiceReview().isEmpty());
        play(mixed);
        var review = views.viewFor(mixed, OWNER).practiceReview();
        assertTrue(review.getFirst().fantasyland());
        assertFalse(review.getLast().fantasyland());
        assertEquals(13, count(review.getLast().opponent()));

        Room doubled = restored(
                new PlayerBoard(OWNER, true, new Board(), cards("Qh Qd 8c 8d 8s 4h 2s 3s 4s 5s 6s Ah 5c")),
                new PlayerBoard(SECOND, true, new Board(), cards("As Ks Qs Js Ts 9c 9d 9h 9s 2c Ac Ad 3d")),
                Street.COMPLETE, List.of());
        assertEquals(OWNER, doubled.practiceActor());
        play(doubled);
        assertEquals(SECOND, doubled.practiceActor());
        play(doubled);
        assertTrue(views.viewFor(doubled, OWNER).practiceReview().stream().allMatch(d -> d.fantasyland()));
    }

    private static Room restored(PlayerBoard first, PlayerBoard second, Street street, List<String> active) {
        var seats = List.of(new Seat(0, OWNER, "Seat 1", true), new Seat(1, SECOND, "Seat 2", false));
        var hand = PineappleHand.restore(List.of(OWNER, SECOND), active, Map.of(OWNER, first, SECOND, second),
                List.of(), street, 0);
        return Room.restore("PRACT1", null, seats, RoomStatus.IN_PROGRESS, hand, null, Set.of(),
                Map.of(OWNER, 0, SECOND, 0), 5, Instant.now(), Instant.now(),
                new PracticeSnapshot(true, Map.of(), List.of(), Map.of()));
    }

    private static int count(poker.ofc.room.api.PracticeDecision.Rows rows) {
        return rows.top().size() + rows.middle().size() + rows.bottom().size();
    }

    private static void play(Room room) {
        room.applyPracticeMove(OWNER, UUID.randomUUID().toString(), room.version(), move(room));
    }

    private static TurnMove move(Room room) {
        String id = room.practiceActor();
        var player = room.currentHand().boardOf(id);
        var draw = player.pendingCards();
        Card discard = draw.size() == 3 ? draw.getLast() : null;
        int toPlace = draw.size() - (discard == null ? 0 : 1);
        var placements = new ArrayList<Placement>();
        for (Row row : Row.values()) {
            for (int slot = 0; slot < player.board().remainingCapacity(row) && placements.size() < toPlace; slot++) {
                placements.add(new Placement(draw.get(placements.size()), row));
            }
        }
        return new TurnMove(id, placements, discard);
    }

    private static List<Card> cards(String value) {
        return List.of(value.split(" ")).stream().map(Card::fromCode).toList();
    }
}
