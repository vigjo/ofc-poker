package poker.ofc.room.api;

import poker.ofc.domain.board.Board;
import poker.ofc.domain.board.Row;
import poker.ofc.domain.card.Card;
import poker.ofc.domain.game.Placement;

import java.util.List;

public record PracticeDecision(String playerId, boolean fantasyland, Rows hero, Rows opponent,
                               List<Card> draw, List<Card> discards, List<Placement> placements, Card discard) {
    public record Rows(List<Card> top, List<Card> middle, List<Card> bottom) {
        public static Rows copyOf(Board board) {
            return new Rows(List.copyOf(board.cards(Row.TOP)), List.copyOf(board.cards(Row.MIDDLE)),
                    List.copyOf(board.cards(Row.BOTTOM)));
        }
    }
}
