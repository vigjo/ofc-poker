package poker.ofc.study;

import poker.ofc.domain.board.Board;
import poker.ofc.domain.card.Card;
import poker.ofc.domain.eval.FiveCardEvaluator;
import poker.ofc.domain.eval.HandRank;
import poker.ofc.domain.eval.Royalties;
import poker.ofc.domain.eval.ThreeCardEvaluator;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

final class FantasylandSolver {
    private static final int SIZE = 13;
    private static final int FULL = (1 << SIZE) - 1;

    record Request(List<String> draw) {
        List<Card> validate() {
            if (draw == null || draw.size() != SIZE) {
                throw invalid("Enter exactly 13 Fantasyland cards.");
            }
            var cards = new ArrayList<Card>(SIZE);
            var seen = new HashSet<Card>();
            for (String code : draw) {
                Card card;
                try {
                    card = Card.fromCode(code);
                } catch (IllegalArgumentException error) {
                    throw invalid("Invalid card " + code + ". Use a code such as Ah or Tc.");
                }
                if (!seen.add(card)) throw invalid(card.code() + " appears more than once.");
                cards.add(card);
            }
            return cards.stream().sorted(StudyRequest.CARD_ORDER).toList();
        }

        private static StudyRequest.InvalidSpot invalid(String message) {
            return new StudyRequest.InvalidSpot(Map.of("draw", message));
        }
    }

    record Result(Arrangement best, int partitions) {}
    record Arrangement(List<Card> top, List<Card> middle, List<Card> bottom, int royalties, boolean stays) {}

    Result analyze(List<Card> cards) {
        HandRank[] ranks = new HandRank[FULL + 1];
        int[] middleRoyalties = new int[FULL + 1];
        int[] bottomRoyalties = new int[FULL + 1];
        List<Integer> topMasks = new ArrayList<>();
        for (int mask = 1; mask <= FULL; mask++) {
            int size = Integer.bitCount(mask);
            if (size == 3) {
                ranks[mask] = ThreeCardEvaluator.evaluate(subset(cards, mask));
                topMasks.add(mask);
            } else if (size == 5) {
                var rank = FiveCardEvaluator.evaluate(subset(cards, mask));
                ranks[mask] = rank;
                middleRoyalties[mask] = Royalties.middleRow(rank);
                bottomRoyalties[mask] = Royalties.bottomRow(rank);
            }
        }

        int bestTop = 0;
        int bestMiddle = 0;
        int bestRoyalties = -1;
        int partitions = 0;
        for (int top : topMasks) {
            int rest = FULL ^ top;
            int topRoyalty = Royalties.topRow(ranks[top]);
            for (int middle = rest; middle > 0; middle = (middle - 1) & rest) {
                if (Integer.bitCount(middle) != 5) continue;
                partitions++;
                int bottom = rest ^ middle;
                int royalties = topRoyalty + middleRoyalties[middle] + bottomRoyalties[bottom];
                if (royalties > bestRoyalties && ranks[top].compareTo(ranks[middle]) <= 0
                        && ranks[middle].compareTo(ranks[bottom]) <= 0) {
                    bestRoyalties = royalties;
                    bestTop = top;
                    bestMiddle = middle;
                }
            }
        }
        if (bestRoyalties < 0) return new Result(null, partitions);

        List<Card> top = subset(cards, bestTop);
        List<Card> middle = subset(cards, bestMiddle);
        List<Card> bottom = subset(cards, FULL ^ bestTop ^ bestMiddle);
        var best = new Arrangement(top, middle, bottom, bestRoyalties,
                Board.restore(top, middle, bottom).qualifiesToStayInFantasyland());
        return new Result(best, partitions);
    }

    private static List<Card> subset(List<Card> cards, int mask) {
        List<Card> selected = new ArrayList<>(Integer.bitCount(mask));
        for (int bits = mask; bits != 0; bits &= bits - 1) {
            selected.add(cards.get(Integer.numberOfTrailingZeros(bits)));
        }
        return selected;
    }
}
