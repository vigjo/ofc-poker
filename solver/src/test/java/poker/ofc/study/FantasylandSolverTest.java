package poker.ofc.study;

import org.junit.jupiter.api.Test;
import poker.ofc.domain.board.Board;
import poker.ofc.domain.card.Card;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FantasylandSolverTest {
    private static final List<String> DEAL =
            List.of("As", "Ks", "Qs", "Js", "Ts", "9c", "9d", "9h", "9s", "2c", "Ac", "Ad", "3d");

    @Test
    void matchesExhaustiveBoardScoringAndKeepsStableTies() {
        var solver = new FantasylandSolver();
        List<Card> draw = new FantasylandSolver.Request(DEAL).validate();
        var result = solver.analyze(draw);
        assertEquals(72_072, result.partitions());
        assertNotNull(result.best());
        assertEquals(result, solver.analyze(new FantasylandSolver.Request(DEAL.reversed()).validate()));
        var best = result.best();
        Board bestBoard = Board.restore(best.top(), best.middle(), best.bottom());
        assertFalse(bestBoard.isFouled());
        assertEquals(bestBoard.royaltyTotal(), best.royalties());
        assertEquals(bestBoard.qualifiesToStayInFantasyland(), best.stays());
        assertEquals(referenceRoyalties(draw), best.royalties());
    }

    @Test
    void validatesDrawCountAndDuplicateCardCodes() {
        assertThrows(StudyRequest.InvalidSpot.class, () -> new FantasylandSolver.Request(List.of("As")).validate());
        var duplicate = new ArrayList<>(DEAL);
        duplicate.set(12, "as");
        assertThrows(StudyRequest.InvalidSpot.class, () -> new FantasylandSolver.Request(duplicate).validate());
    }

    private static int referenceRoyalties(List<Card> cards) {
        int best = -1;
        for (int a = 0; a < 11; a++) {
            for (int b = a + 1; b < 12; b++) {
                for (int c = b + 1; c < 13; c++) {
                    var top = List.of(cards.get(a), cards.get(b), cards.get(c));
                    var remaining = new ArrayList<>(cards);
                    remaining.removeAll(top);
                    for (int mask = 0; mask < 1 << remaining.size(); mask++) {
                        if (Integer.bitCount(mask) != 5) continue;
                        var middle = new ArrayList<Card>(5);
                        var bottom = new ArrayList<Card>(5);
                        for (int i = 0; i < remaining.size(); i++) {
                            ((mask & (1 << i)) != 0 ? middle : bottom).add(remaining.get(i));
                        }
                        Board board = Board.restore(top, middle, bottom);
                        if (!board.isFouled()) best = Math.max(best, board.royaltyTotal());
                    }
                }
            }
        }
        return best;
    }
}
