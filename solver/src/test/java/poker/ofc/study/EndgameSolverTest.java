package poker.ofc.study;

import org.junit.jupiter.api.Test;
import poker.ofc.domain.board.Board;
import poker.ofc.domain.board.Row;
import poker.ofc.domain.card.Card;
import poker.ofc.domain.card.Rank;
import poker.ofc.domain.card.Suit;
import poker.ofc.domain.game.ScoringEngine;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class EndgameSolverTest {
    private static final StudyRequest.Rows HERO = rows("Qh Qd", "8c 8d 8s 4h", "9s Ts Js Qs Ks");
    private static final StudyRequest.Rows COMPLETE = rows("Jd Jc 3s", "7c 7d 7s Kc 4c", "2h 5h 6h 9h Th");
    private static final StudyRequest.Rows INCOMPLETE = rows("Jd Jc", "7c 7d 7s 4c", "2h 5h 6h 9h Th");
    private static final List<String> DRAW = List.of("Ah", "2c", "8h");
    private final EndgameSolver solver = new EndgameSolver();

    @Test
    void ranksAllSixMovesAgainstCompletedOpponent() {
        var analysis = solve(HERO, COMPLETE, DRAW);
        assertEquals("second", analysis.actionOrder());
        assertEquals(1, analysis.outcomes());
        assertEquals(List.of(36.0, 36.0, 18.0, 18.0, 18.0, 18.0),
                analysis.moves().stream().map(EndgameSolver.Result::ev).toList());
        assertEquals(List.of(0.0, 0.0, 18.0, 18.0, 18.0, 18.0),
                analysis.moves().stream().map(EndgameSolver.Result::evGap).toList());
        assertTrue(analysis.moves().getFirst().fantasyland());
        assertFalse(analysis.moves().getFirst().fouled());
    }

    @Test
    void handlesThreeSameRowMovesAndACompleteDoubleFoul() {
        var hero = rows("Ac", "8c 8d 8s 4h 2d", "9s Ts Js Qs Ks");
        var opponent = rows("Jh Jc Jd", "7c 7d 7s Kc 4c", "2h 4d 6h 9h Th");
        var analysis = solve(hero, opponent, List.of("Ah", "Ad", "2c"));
        assertEquals(3, analysis.moves().size());
        // Pair AA stays clean. AAA outranks the middle and both players foul.
        assertEquals(List.of(32.0, 32.0, 0.0), analysis.moves().stream().map(EndgameSolver.Result::ev).toList());
        assertTrue(analysis.moves().getLast().fouled());
        assertFalse(analysis.moves().getLast().fantasyland());
    }

    @Test
    void scoresTiedRowsAndAppliesNormalFantasylandEntryRule() {
        var hero = rows("2c", "7c 7d 7h 8c 8d", "9c 9d 9h Tc Td");
        var opponent = rows("2d 3d 4d", "7s 6s 6d 8h 8s", "9s Ts Qd Kh Ad");
        // Opponent fouls because their pair-heavy middle outranks the high-card bottom.
        var analysis = solve(hero, opponent, List.of("3c", "4c", "5c"));
        assertTrue(analysis.moves().stream().allMatch(move -> move.ev() == 24.0));
        assertTrue(analysis.moves().stream().noneMatch(EndgameSolver.Result::fantasyland));

        var cleanHero = rows("2c", "5c 5d 8c Tc Kc", "9c 9d 9h 6c 6d");
        var cleanOpponent = rows("2d 3d 4d", "5h 5s 8h Th Kh", "Js Jd Jc 7c 7d");
        var tied = solve(cleanHero, cleanOpponent, List.of("3c", "4c", "As"));
        double tiedTop = tied.moves().stream().filter(move -> move.move().discard().equals(Card.fromCode("As")))
                .mapToDouble(EndgameSolver.Result::ev).findFirst().orElseThrow();
        assertEquals(-1.0, tiedTop);
    }

    @Test
    void firstToActMatchesStraightforwardDrawAndReplyEnumeration() {
        var request = new StudyRequest(HERO, INCOMPLETE, DRAW, List.of("3s", "Kc", "Ac"));
        var spot = request.validate();
        var analysis = solver.analyze(spot);
        assertEquals("first", analysis.actionOrder());
        assertEquals("uniform-draw-best-score-response", analysis.model());
        assertEquals(2024, analysis.outcomes());
        assertEquals(2925, solve(HERO, INCOMPLETE, DRAW).outcomes());
        assertEquals(analysis, solver.analyze(new StudyRequest(HERO, INCOMPLETE,
                List.of("8h", "Ah", "2c"), List.of("Ac", "3s", "Kc")).validate()));
        List<Card> unseen = new ArrayList<>();
        for (Rank rank : Rank.values()) {
            for (Suit suit : Suit.values()) {
                Card card = new Card(rank, suit);
                if (!spot.knownCards().contains(card)) unseen.add(card);
            }
        }
        for (var result : analysis.moves()) {
            Map<Row, List<Card>> additions = new EnumMap<>(Row.class);
            for (var placement : result.move().placements()) {
                additions.computeIfAbsent(placement.row(), row -> new ArrayList<>()).add(placement.card());
            }
            Board hero = Board.restore(append(spot.hero(), Row.TOP, additions),
                    append(spot.hero(), Row.MIDDLE, additions), append(spot.hero(), Row.BOTTOM, additions));
            int sum = 0;
            int outcomes = 0;
            for (int a = 0; a < unseen.size(); a++) {
                for (int b = a + 1; b < unseen.size(); b++) {
                    for (int c = b + 1; c < unseen.size(); c++) {
                        sum += bestReply(hero, spot.opponent(), List.of(unseen.get(a), unseen.get(b), unseen.get(c)));
                        outcomes++;
                    }
                }
            }
            assertEquals(analysis.outcomes(), outcomes);
            assertEquals((double) sum / outcomes, result.ev());
        }
    }

    @Test
    void validatesLocationsCountsAndCodes() {
        var wrongRows = rows("Qh Qd As 2c", "8c 8d 8s 4h", "9s Ts Js Qs Ks");
        var invalid = new StudyRequest(wrongRows, INCOMPLETE, List.of("jd", "xx", "2h"), List.of("Qh", "Ah"));
        var errors = assertThrows(StudyRequest.InvalidSpot.class, invalid::validate).fields;
        assertEquals("Enter up to 3 cards.", errors.get("hero.top"));
        assertEquals("Jd appears more than once.", errors.get("draw"));
        assertEquals("Jd appears more than once.", errors.get("opponent.top"));
        assertTrue(assertThrows(StudyRequest.InvalidSpot.class,
                () -> new StudyRequest(HERO, INCOMPLETE, List.of("xx", "Ah", "2c"), null).validate())
                .fields.get("draw").contains("Invalid card xx"));
        assertTrue(assertThrows(StudyRequest.InvalidSpot.class,
                () -> new StudyRequest(HERO, rows("Jd", "", ""), DRAW, null).validate())
                .fields.containsKey("opponent"));
        assertTrue(assertThrows(StudyRequest.InvalidSpot.class,
                () -> new StudyRequest(HERO, COMPLETE, DRAW, List.of("Qh")).validate())
                .fields.containsKey("discards"));
    }

    private static List<Card> append(Board board, Row row, Map<Row, List<Card>> additions) {
        var cards = new ArrayList<>(board.cards(row));
        cards.addAll(additions.getOrDefault(row, List.of()));
        return cards;
    }

    private static int bestReply(Board hero, Board opponent, List<Card> draw) {
        int worstHeroScore = Integer.MAX_VALUE;
        for (Card top : draw) {
            for (Card middle : draw) {
                if (!top.equals(middle)) {
                    Board reply = Board.restore(append(opponent, Row.TOP, Map.of(Row.TOP, List.of(top))),
                            append(opponent, Row.MIDDLE, Map.of(Row.MIDDLE, List.of(middle))), opponent.cards(Row.BOTTOM));
                    int score = ScoringEngine.score(List.of("h", "o"), Map.of("h", hero, "o", reply))
                            .playerResult("h").total();
                    worstHeroScore = Math.min(worstHeroScore, score);
                }
            }
        }
        return worstHeroScore;
    }

    private EndgameSolver.Analysis solve(StudyRequest.Rows hero, StudyRequest.Rows opponent, List<String> draw) {
        return solver.analyze(new StudyRequest(hero, opponent, draw, List.of()).validate());
    }

    private static StudyRequest.Rows rows(String top, String middle, String bottom) {
        return new StudyRequest.Rows(cards(top), cards(middle), cards(bottom));
    }

    private static List<String> cards(String cards) {
        return cards.isEmpty() ? List.of() : List.of(cards.split(" "));
    }
}
