package poker.ofc.study;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BrowserReferenceTest {
    @Test
    void browserFixturesMatchTheJavaSolvers() throws Exception {
        var json = new ObjectMapper();
        var fixtures = json.readTree(Path.of("web", "e2e", "java-reference.json").toFile());
        var endgame = new EndgameSolver();
        for (var fixture : fixtures.required("finalStreet")) {
            var spot = json.treeToValue(fixture.required("input"), StudyRequest.class).validate();
            assertEquals(fixture.required("expected"), json.valueToTree(endgame.analyze(spot)));
        }
        var fantasyland = fixtures.required("fantasyland");
        var draw = json.treeToValue(fantasyland.required("input"), FantasylandSolver.Request.class).validate();
        assertEquals(fantasyland.required("expected"), json.valueToTree(new FantasylandSolver().analyze(draw)));
    }
}
