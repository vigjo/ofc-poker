package poker.ofc.domain.game;

import poker.ofc.domain.board.Board;
import poker.ofc.domain.board.Row;
import poker.ofc.domain.eval.HandRank;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Scores a set of completed boards using the standard head-to-head Pineapple
 * OFC "1-6" convention: each pair of players compares rows independently
 * (+1/-1/0 per row), a 3-0 sweep of the three rows adds a further +/-3 scoop
 * bonus, and each player's royalty total (already zero if fouled) is added
 * as a differential against every opponent. A player who fouls automatically
 * loses all three rows (and is scooped) against any opponent who did not
 * foul; two fouled players push against each other. See docs/rules.md.
 */
public final class ScoringEngine {

    private ScoringEngine() {
    }

    /** A completed board's scoring values, reusable across head-to-head comparisons. */
    public static final class EvaluatedBoard {
        private final boolean fouled;
        private final int royalties;
        private final HandRank[] ranks;

        private EvaluatedBoard(Board board) {
            fouled = board.isFouled();
            royalties = board.royaltyTotal();
            ranks = new HandRank[Row.values().length];
            if (!fouled) {
                for (Row row : Row.values()) {
                    ranks[row.ordinal()] = board.handRank(row);
                }
            }
        }
    }

    public static EvaluatedBoard evaluate(Board board) {
        if (!board.isComplete()) {
            throw new IllegalStateException("Cannot evaluate an incomplete board");
        }
        return new EvaluatedBoard(board);
    }

    public static HandResult score(List<String> playerIds, Map<String, Board> boards) {
        return score(playerIds, boards, Set.of());
    }

    private static HandResult score(List<String> playerIds, Map<String, Board> boards, Set<String> fantasyland) {
        Map<String, EvaluatedBoard> evaluated = new LinkedHashMap<>();
        for (String playerId : playerIds) {
            Board board = boards.get(playerId);
            if (!board.isComplete()) {
                throw new IllegalStateException("Cannot score an incomplete board for " + playerId);
            }
            evaluated.put(playerId, evaluate(board));
        }

        List<PlayerResult> results = new ArrayList<>();
        for (String playerId : playerIds) {
            Board board = boards.get(playerId);
            EvaluatedBoard self = evaluated.get(playerId);
            List<PairwiseResult> vsOpponents = new ArrayList<>();
            int total = 0;

            for (String opponentId : playerIds) {
                if (opponentId.equals(playerId)) {
                    continue;
                }
                PairwiseResult result = scorePair(self, evaluated.get(opponentId), opponentId);
                vsOpponents.add(result);
                total += result.total();
            }

            boolean fantasylandNext = fantasyland.contains(playerId)
                    ? board.qualifiesToStayInFantasyland() : board.qualifiesForFantasyland();
            results.add(new PlayerResult(playerId, self.fouled, self.royalties, total, vsOpponents, fantasylandNext));
        }
        return new HandResult(results);
    }

    /** Convenience overload for scoring a fully played {@link PineappleHand} directly. */
    public static HandResult score(PineappleHand hand) {
        if (!hand.isComplete()) {
            throw new IllegalStateException("Cannot score an incomplete hand");
        }
        Map<String, Board> boards = new LinkedHashMap<>();
        for (String playerId : hand.seatOrder()) {
            boards.put(playerId, hand.boardOf(playerId).board());
        }
        var fantasyland = hand.seatOrder().stream().filter(id -> hand.boardOf(id).isFantasyland())
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        return score(hand.seatOrder(), boards, fantasyland);
    }

    public static PairwiseResult scorePair(EvaluatedBoard self, EvaluatedBoard opponent, String opponentId) {
        int royaltyDifferential = self.royalties - opponent.royalties;

        if (self.fouled && opponent.fouled) {
            return PairwiseResult.of(opponentId, 0, 0, 0);
        }
        if (self.fouled) {
            return PairwiseResult.of(opponentId, -3, -3, royaltyDifferential);
        }
        if (opponent.fouled) {
            return PairwiseResult.of(opponentId, 3, 3, royaltyDifferential);
        }

        int rowPoints = 0;
        for (int row = 0; row < self.ranks.length; row++) {
            rowPoints += Integer.signum(self.ranks[row].compareTo(opponent.ranks[row]));
        }
        int scoopBonus = rowPoints == 3 ? 3 : rowPoints == -3 ? -3 : 0;
        return PairwiseResult.of(opponentId, rowPoints, scoopBonus, royaltyDifferential);
    }
}
