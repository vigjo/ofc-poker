package poker.ofc.study;

import poker.ofc.domain.board.Board;
import poker.ofc.domain.board.Row;
import poker.ofc.domain.card.Card;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

record StudyRequest(Rows hero, Rows opponent, List<String> draw, List<String> discards) {
    static final Comparator<Card> CARD_ORDER = Comparator.comparing(Card::code);

    record Rows(List<String> top, List<String> middle, List<String> bottom) {}

    record Spot(Board hero, Board opponent, List<Card> draw, Set<Card> knownCards) {}

    Spot validate() {
        var validation = new Validation();
        Board heroBoard = validation.board("hero", hero, Set.of(11));
        Board opponentBoard = validation.board("opponent", opponent, Set.of(11, 13));
        List<Card> heroDraw = validation.cards("draw", draw, 3, 3).stream().sorted(CARD_ORDER).toList();
        if (discards != null) {
            validation.cards("discards", discards, 0, 3);
        }
        if (!validation.errors.isEmpty()) {
            throw new InvalidSpot(validation.errors);
        }
        return new Spot(heroBoard, opponentBoard, heroDraw, Set.copyOf(validation.cardFields.keySet()));
    }

    static final class InvalidSpot extends IllegalArgumentException {
        final Map<String, String> fields;

        InvalidSpot(Map<String, String> fields) {
            super("Check the highlighted fields.");
            this.fields = fields;
        }
    }

    private static final class Validation {
        private final Map<String, String> errors = new LinkedHashMap<>();
        private final Map<Card, String> cardFields = new LinkedHashMap<>();

        Board board(String field, Rows rows, Set<Integer> validCounts) {
            if (rows == null) {
                errors.put(field, "Enter all three rows.");
                return new Board();
            }
            List<Card> top = cards(field + ".top", rows.top(), 0, Row.TOP.capacity());
            List<Card> middle = cards(field + ".middle", rows.middle(), 0, Row.MIDDLE.capacity());
            List<Card> bottom = cards(field + ".bottom", rows.bottom(), 0, Row.BOTTOM.capacity());
            if (errors.keySet().stream().noneMatch(key -> key.startsWith(field + "."))) {
                int count = top.size() + middle.size() + bottom.size();
                if (!validCounts.contains(count)) {
                    errors.put(field, field.equals("hero")
                            ? "Your board must contain 11 placed cards."
                            : "Enter 11 cards if the opponent acts after you, or 13 if they have finished.");
                }
            }
            return Board.restore(top, middle, bottom);
        }

        List<Card> cards(String field, List<String> codes, int min, int max) {
            if (codes == null || codes.size() < min || codes.size() > max) {
                errors.put(field, min == max ? "Enter exactly " + min + " cards."
                        : "Enter up to " + max + " cards.");
                return List.of();
            }
            List<Card> cards = new ArrayList<>(codes.size());
            for (String code : codes) {
                Card card;
                try {
                    card = Card.fromCode(code);
                } catch (IllegalArgumentException exception) {
                    errors.putIfAbsent(field, "Invalid card " + code + ". Use a code such as Ah or Tc.");
                    continue;
                }
                String previous = cardFields.putIfAbsent(card, field);
                if (previous != null) {
                    String message = card.code() + " appears more than once.";
                    errors.putIfAbsent(field, message);
                    errors.putIfAbsent(previous, message);
                }
                cards.add(card);
            }
            return cards;
        }
    }
}
