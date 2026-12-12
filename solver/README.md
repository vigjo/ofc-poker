# OFC Study

OFC Study ranks the final-street moves in heads-up Pineapple OFC using the
[game's scoring rules](../docs/rules.md). Enter a spot manually to analyze it in your browser.

## Run locally

With JDK 25 and Node.js 24 installed, run these commands from the repository root.

```powershell
backend\mvnw.cmd -f solver/pom.xml -Pwasm package
npm --prefix solver/web ci
npm --prefix solver/web run build
npm --prefix solver/web run preview
```

On macOS and Linux, use `./backend/mvnw`. Open [OFC Study](http://127.0.0.1:8788).
The Wasm build uses TeaVM and runs in a worker. Safari on iOS 18.2 or later
supports the required Wasm GC feature. For local practice review, keep this
preview running alongside the OFC frontend and room API. The main frontend
development server forwards Wasm assets to the static preview.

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

## Practice review

In the OFC lobby, **Play both seats** starts a private practice room. Choose
whether to enable **Solver feedback after each hand** when creating it.
The practice review uses the acting seat’s decision-time view for final
street moves and the 13 dealt cards for Fantasyland arrangements.

The Java tests run as part of `package`. To run the parity and browser tests
after building with `-Pwasm`, run `npx playwright install chromium webkit`
and `npm run test:browser` from `solver/web`.

On a Windows development machine with an Intel Core i7-8750H, desktop WebKit,
and a local Caddy proxy, the 2,925-draw example reached p95 in 197 ms
over 20 warm runs.

## iPhone release check

On the preview deployment, open `/ofc/solver/` on the target iPhone in Safari.
Load the **Act first** example without earlier discards. Record the device,
iOS version and connection. On both Wi-Fi and cellular, measure from
tapping **Analyze spot** to the ranked moves appearing. Capture one cold run
in a fresh browser session, then repeat 20 times on the same page. Use the
19th sorted warm result as the p95. The On-device release target is below
500 ms. Confirm every run shows 2,925 draws and the same ranking.
