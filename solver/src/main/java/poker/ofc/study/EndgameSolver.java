package poker.ofc.study;

import poker.ofc.domain.board.Board;
import poker.ofc.domain.board.Row;
import poker.ofc.domain.card.Card;
import poker.ofc.domain.card.Rank;
import poker.ofc.domain.card.Suit;
import poker.ofc.domain.game.Placement;
import poker.ofc.domain.game.ScoringEngine;
import poker.ofc.domain.game.ScoringEngine.EvaluatedBoard;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

final class EndgameSolver {
    private static final List<Card> DECK = Stream.of(Suit.values())
            .flatMap(suit -> Stream.of(Rank.values()).map(rank -> new Card(rank, suit)))
            .sorted(StudyRequest.CARD_ORDER)
            .toList();

    record Analysis(String actionOrder, String model, int outcomes, List<Result> moves) {}
    record Result(Move move, double ev, double evGap, boolean fouled, boolean fantasyland) {}
    record Move(List<Placement> placements, Card discard) {}

    private record Candidate(Move move, Board board, EvaluatedBoard evaluated) {
        private Candidate(Move move, Board board) {
            this(move, board, ScoringEngine.evaluate(board));
        }
    }
    private record Scored(Candidate candidate, int pointSum) {}

    Analysis analyze(StudyRequest.Spot spot) {
        List<Candidate> candidates = moves(spot.hero(), spot.draw()).stream()
                .map(move -> new Candidate(move, complete(spot.hero(), move)))
                .toList();
        if (spot.opponent().isComplete()) {
            EvaluatedBoard opponent = ScoringEngine.evaluate(spot.opponent());
            return rank("second", "completed-opponent-board", 1, candidates.stream()
                    .map(candidate -> new Scored(candidate, score(candidate, opponent)))
                    .toList());
        }

        List<Card> unseen = DECK.stream().filter(card -> !spot.knownCards().contains(card)).toList();
        Row[] slots = openSlots(spot.opponent());
        // A reply's score depends on its two placed cards. Reuse it for each possible discard.
        int[][] replyScores = new int[candidates.size()][unseen.size() * unseen.size()];
        for (int first = 0; first < unseen.size(); first++) {
            for (int second = 0; second < unseen.size(); second++) {
                if (first == second || (slots[0] == slots[1] && first > second)) {
                    continue;
                }
                Board reply = complete(spot.opponent(), List.of(
                        new Placement(unseen.get(first), slots[0]), new Placement(unseen.get(second), slots[1])));
                EvaluatedBoard opponent = ScoringEngine.evaluate(reply);
                for (int move = 0; move < candidates.size(); move++) {
                    replyScores[move][first * unseen.size() + second] = score(candidates.get(move), opponent);
                }
            }
        }
        int outcomes = unseen.size() * (unseen.size() - 1) * (unseen.size() - 2) / 6;
        List<Scored> scored = new ArrayList<>();
        for (int move = 0; move < candidates.size(); move++) {
            scored.add(new Scored(candidates.get(move),
                    sumAgainstBestReplies(replyScores[move], unseen.size(), slots[0] != slots[1])));
        }
        return rank("first", "uniform-draw-best-score-response", outcomes, scored);
    }

    private static int sumAgainstBestReplies(int[] scores, int size, boolean distinctRows) {
        int sum = 0;
        for (int first = 0; first < size - 2; first++) {
            for (int second = first + 1; second < size - 1; second++) {
                for (int third = second + 1; third < size; third++) {
                    // Heads-up points are zero-sum, so the strongest opponent reply minimizes hero's score.
                    int bestReply = Math.min(scores[first * size + second],
                            Math.min(scores[first * size + third], scores[second * size + third]));
                    if (distinctRows) {
                        bestReply = Math.min(bestReply, Math.min(scores[second * size + first],
                                Math.min(scores[third * size + first], scores[third * size + second])));
                    }
                    sum += bestReply;
                }
            }
        }
        return sum;
    }

    private static Analysis rank(String order, String model, int outcomes, List<Scored> scored) {
        List<Scored> ranked = scored.stream()
                .sorted(Comparator.comparingInt(Scored::pointSum).reversed())
                .toList();
        int best = ranked.getFirst().pointSum();
        return new Analysis(order, model, outcomes, ranked.stream().map(result -> {
            Board board = result.candidate().board();
            return new Result(result.candidate().move(), (double) result.pointSum() / outcomes,
                    (double) (best - result.pointSum()) / outcomes, board.isFouled(),
                    board.qualifiesForFantasyland());
        }).toList());
    }

    private static List<Move> moves(Board board, List<Card> draw) {
        Row[] slots = openSlots(board);
        List<Move> moves = new ArrayList<>(6);
        for (int discard = 0; discard < draw.size(); discard++) {
            Card first = draw.get((discard + 1) % 3);
            Card second = draw.get((discard + 2) % 3);
            moves.add(new Move(List.of(new Placement(first, slots[0]), new Placement(second, slots[1])),
                    draw.get(discard)));
            if (slots[0] != slots[1]) {
                moves.add(new Move(List.of(new Placement(second, slots[0]), new Placement(first, slots[1])),
                        draw.get(discard)));
            }
        }
        return moves;
    }

    private static Row[] openSlots(Board board) {
        List<Row> slots = new ArrayList<>(2);
        for (Row row : Row.values()) {
            for (int open = 0; open < board.remainingCapacity(row); open++) {
                slots.add(row);
            }
        }
        return slots.toArray(Row[]::new);
    }

    private static int score(Candidate hero, EvaluatedBoard opponent) {
        return ScoringEngine.scorePair(hero.evaluated(), opponent, "opponent").total();
    }

    private static Board complete(Board board, Move move) {
        return complete(board, move.placements());
    }

    private static Board complete(Board board, List<Placement> placements) {
        Board completed = Board.restore(board.cards(Row.TOP), board.cards(Row.MIDDLE), board.cards(Row.BOTTOM));
        for (Placement placement : placements) {
            completed.place(placement.row(), placement.card());
        }
        return completed;
    }
}
