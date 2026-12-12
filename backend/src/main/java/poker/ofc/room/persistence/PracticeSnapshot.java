package poker.ofc.room.persistence;

import poker.ofc.domain.card.Card;
import poker.ofc.room.api.PracticeDecision;

import java.util.List;
import java.util.Map;

public record PracticeSnapshot(boolean solverFeedback, Map<String, List<Card>> discards,
                               List<PracticeDecision> decisions, Map<String, String> lastRequests) {}
