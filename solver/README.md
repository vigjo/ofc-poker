# OFC Study

OFC Study ranks the final-street moves in heads-up Pineapple OFC using the
[game's scoring rules](../docs/rules.md). Enter a spot manually and choose
**On-device** to run the solver in your browser or **VPS** to use the Java API.

## Run locally

With JDK 25 and Node.js 24 installed, run these commands from the repository root.

```powershell
backend\mvnw.cmd -f solver/pom.xml -Pwasm package
npm --prefix solver/web ci
npm --prefix solver/web run build
java -cp "solver/target/ofc-study-1.0.0-SNAPSHOT.jar;solver/target/dependency/*" poker.ofc.study.StudyServer
```

On macOS and Linux, use `./backend/mvnw` and replace the classpath semicolon
with a colon. Open [OFC Study](http://127.0.0.1:8787). The server optionally
accepts the path to the built web directory and a port, in that order.

The Wasm build uses TeaVM and runs in a worker. Safari on iOS 18.2 or later
supports the required Wasm GC feature. The solver only uploads the spot when
you select VPS and click Analyze. For a plain JVM build, omit `-Pwasm` and
choose VPS in the locally served page.

Enter the 11 cards on your board, your final draw, and the opponent's board.
Use 11 cards for an opponent who still has to act and 13 for a completed
opponent. Enter up to three earlier discards of your own if known.

## Read the results

- When you act second, each value is the exact score against the completed
  opponent board.
- When you act first, every possible three-card draw from the unseen deck
  has equal weight. For each draw, the opponent chooses their highest-scoring
  reply against your completed board. The analysis uses the cards entered in
  the spot to constrain the draw. Earlier placements may carry additional
  information about hidden discards.
- A foul or Fantasyland entry is determined by the completed hero board for
  each candidate. Ranking uses current-hand points and Fantasyland entry is
  shown separately.

## Local API

`POST /api/v1/analyze` accepts JSON with `hero` and `opponent` objects
containing `top`, `middle`, and `bottom` card arrays, a three-card `draw`
array, and an optional `discards` array. Use card codes such as `Ah` and
`Tc`. The response contains `actionOrder`, `model`, `outcomes`, and
`moves` in descending EV order. Every result includes `move.placements`
(card and row), `move.discard`, `ev`, `evGap`, `fouled`, and `fantasyland`.
Invalid input returns HTTP 400 with an `errors` object keyed by field,
for example `hero.top` or `draw`.

`POST /api/v1/fantasyland` accepts a `draw` array of 13 distinct cards.
Its `best` result gives the highest-royalty legal `top`, `middle`, and
`bottom` rows, total `royalties`, and whether the board `stays` in
Fantasyland. It returns `best: null` when every arrangement fouls, and
`partitions` records the number of assignments examined. Both endpoints
share one active VPS solve slot.

The Java tests run as part of `package`. To run the parity and browser tests
after building with `-Pwasm`, run `npx playwright install chromium webkit`
and `npm run test:browser` from `solver/web`.

On a Windows development machine with an Intel Core i7-8750H, desktop WebKit,
and a local Caddy proxy, the 2,925-draw example reached p95 in 197 ms
on-device and 235 ms through Java over local HTTP. Each mode had 20 warm runs.

## iPhone release check

On the preview deployment, open `/ofc/solver/` on the target iPhone in Safari.
Load the **Act first** example without earlier discards. Record the device,
iOS version, connection, and mode. On both Wi-Fi and cellular, measure from
tapping **Analyze spot** to the ranked moves appearing. Capture one cold run
in a fresh browser session, then repeat 20 times on the same page. Use the
19th sorted warm result as the p95. The On-device release target is below
500 ms. Confirm every run shows 2,925 draws and the same ranking in both modes.
