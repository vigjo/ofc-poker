package poker.ofc.study;

import org.teavm.jso.JSBody;
import org.teavm.jso.JSExport;
import org.teavm.jso.JSObject;
import poker.ofc.domain.card.Card;

import java.util.Arrays;
import java.util.List;

/** Converts structured worker messages to and from the shared Java solver. */
public final class BrowserSolver {
    private static final EndgameSolver SOLVER = new EndgameSolver();
    private static final FantasylandSolver FANTASYLAND = new FantasylandSolver();

    private BrowserSolver() {}

    public static void main(String[] args) {}

    @JSExport
    public static JSObject analyze(String[] heroTop, String[] heroMiddle, String[] heroBottom,
                                   String[] opponentTop, String[] opponentMiddle, String[] opponentBottom,
                                   String[] draw, String[] discards) {
        var request = new StudyRequest(rows(heroTop, heroMiddle, heroBottom),
                rows(opponentTop, opponentMiddle, opponentBottom), Arrays.asList(draw), Arrays.asList(discards));
        try {
            var result = SOLVER.analyze(request.validate());
            JSObject analysis = analysis(result.actionOrder(), result.model(), result.outcomes());
            for (var move : result.moves()) {
                var first = move.move().placements().get(0);
                var second = move.move().placements().get(1);
                addMove(analysis, first.card().code(), first.row().name(), second.card().code(), second.row().name(),
                        move.move().discard().code(), move.ev(), move.evGap(), move.fouled(), move.fantasyland());
            }
            return analysis;
        } catch (StudyRequest.InvalidSpot invalid) {
            JSObject response = errors();
            invalid.fields.forEach((field, message) -> addError(response, field, message));
            return response;
        }
    }

    @JSExport
    public static JSObject analyzeFantasyland(String[] draw) {
        try {
            var result = FANTASYLAND.analyze(new FantasylandSolver.Request(Arrays.asList(draw)).validate());
            var best = result.best();
            JSObject board = best == null ? null : arrangement(codes(best.top()), codes(best.middle()),
                    codes(best.bottom()), best.royalties(), best.stays());
            return fantasylandResult(board, result.partitions());
        } catch (StudyRequest.InvalidSpot invalid) {
            JSObject response = errors();
            invalid.fields.forEach((field, message) -> addError(response, field, message));
            return response;
        }
    }

    private static String[] codes(List<Card> cards) {
        return cards.stream().map(Card::code).toArray(String[]::new);
    }

    @JSBody(params = {"top", "middle", "bottom", "royalties", "stays"},
            script = "return {top, middle, bottom, royalties, stays};")
    private static native JSObject arrangement(String[] top, String[] middle, String[] bottom, int royalties, boolean stays);

    @JSBody(params = {"best", "partitions"}, script = "return {best, partitions};")
    private static native JSObject fantasylandResult(JSObject best, int partitions);

    private static StudyRequest.Rows rows(String[] top, String[] middle, String[] bottom) {
        return new StudyRequest.Rows(Arrays.asList(top), Arrays.asList(middle), Arrays.asList(bottom));
    }

    @JSBody(params = {"actionOrder", "model", "outcomes"}, script = "return {actionOrder, model, outcomes, moves: []};")
    private static native JSObject analysis(String actionOrder, String model, int outcomes);

    @JSBody(params = {"analysis", "firstCard", "firstRow", "secondCard", "secondRow", "discard", "ev", "evGap",
            "fouled", "fantasyland"}, script = """
            const placements = [{card: firstCard, row: firstRow}, {card: secondCard, row: secondRow}];
            analysis.moves.push({move: {placements, discard}, ev, evGap, fouled, fantasyland});
            """)
    private static native void addMove(JSObject analysis, String firstCard, String firstRow, String secondCard,
                                       String secondRow, String discard, double ev, double evGap,
                                       boolean fouled, boolean fantasyland);

    @JSBody(script = "return {errors: {}};")
    private static native JSObject errors();

    @JSBody(params = {"response", "field", "message"}, script = "response.errors[field] = message;")
    private static native void addError(JSObject response, String field, String message);
}
