import { useEffect, useState } from "react";
import {
  analyzeFantasylandOnDevice,
  analyzeOnDevice,
  supportsOnDevice,
} from "../../../solver/web/src/solver-client";
import type {
  Analysis,
  Board,
  FantasylandResult,
  Move,
} from "../../../solver/web/src/solver-client";
import type { PracticeDecision, RoomStateView } from "../api/types";
import { ROWS } from "../api/types";
import { PlayingCard } from "./PlayingCard";
import "./PracticeReview.css";

type ReviewResult = Analysis | FantasylandResult;
type ReviewEntry = { result: ReviewResult } | { error: string };

const WASM_ASSETS = "/ofc/solver/assets/wasm/";
const points = new Intl.NumberFormat("en", { maximumFractionDigits: 2 });

function rows(input: PracticeDecision["hero"]): Board {
  return { top: input?.top ?? [], middle: input?.middle ?? [], bottom: input?.bottom ?? [] };
}

async function solve(decision: PracticeDecision, signal: AbortSignal): Promise<ReviewResult> {
  const draw = decision.draw ?? [];
  const spot = {
    hero: rows(decision.hero),
    opponent: rows(decision.opponent),
    draw,
    discards: decision.discards ?? [],
  };
  const result = decision.fantasyland
    ? await analyzeFantasylandOnDevice({ draw }, WASM_ASSETS, signal)
    : await analyzeOnDevice(spot, WASM_ASSETS, signal);
  if ("errors" in result)
    throw new Error(Object.values(result.errors)[0] || "Could not review this seat.");
  return result;
}

function MoveSummary({ label, move }: { label: string; move: Move }) {
  return (
    <div>
      <h4>{label}</h4>
      <p>
        {points.format(move.ev)} points · {move.fouled ? "Foul" : "Clean"} · Fantasyland{" "}
        {move.fantasyland ? "yes" : "no"}
      </p>
      <ul className="practice-move">
        {move.move.placements.map(({ card, row }) => (
          <li key={card}>
            <PlayingCard card={card} size="sm" /> {row.toLowerCase()}
          </li>
        ))}
        <li>
          <PlayingCard card={move.move.discard} size="sm" /> discard
        </li>
      </ul>
    </div>
  );
}

function FinalStreetReview({ decision, result }: { decision: PracticeDecision; result: Analysis }) {
  const best = result.moves[0];
  const actual = result.moves.find(
    ({ move }) =>
      move.discard === decision.discard &&
      move.placements.length === decision.placements?.length &&
      move.placements.every(({ card, row }) =>
        decision.placements?.some((played) => played.card === card && played.row === row),
      ),
  );
  if (!best || !actual) return <p>The played move could not be matched to this position.</p>;
  return (
    <>
      <p>
        {result.actionOrder === "first"
          ? "Expected points against best replies to all possible draws."
          : "Exact points against the opponent’s completed board."}
      </p>
      <p>
        {actual.evGap === 0
          ? "Your move matched the best EV."
          : `${actual.evGap < 0.01 ? "Less than 0.01" : points.format(actual.evGap)} points behind the best move.`}
      </p>
      <div className="practice-review__compare">
        <MoveSummary label="Played" move={actual} />
        <MoveSummary label="Best move" move={best} />
      </div>
    </>
  );
}

function BoardSummary({
  label,
  board,
  royalties,
  foul,
  stays,
}: {
  label: string;
  board: Board;
  royalties: number;
  foul?: boolean;
  stays: boolean;
}) {
  return (
    <div>
      <h4>{label}</h4>
      <p>
        {royalties} royalty points{foul ? " · Foul" : ""} · Stays in Fantasyland{" "}
        {stays ? "yes" : "no"}
      </p>
      {ROWS.map((row) => (
        <div className="practice-review__row" key={row}>
          <span>{row.toLowerCase()}</span>
          <div>
            {board[row.toLowerCase() as keyof Board].map((card) => (
              <PlayingCard key={card} card={card} size="sm" />
            ))}
          </div>
        </div>
      ))}
    </div>
  );
}

function FantasylandReview({
  decision,
  result,
  state,
}: {
  decision: PracticeDecision;
  result: FantasylandResult;
  state: RoomStateView;
}) {
  const seat = state.lastHandResult?.players?.find(
    (player) => player.playerId === decision.playerId,
  );
  const board: Board = { top: [], middle: [], bottom: [] };
  for (const { row, card } of decision.placements ?? []) {
    if (row && card) board[row.toLowerCase() as keyof Board].push(card);
  }
  const royalties = seat?.royalties ?? 0;
  return (
    <>
      <p>
        {result.best
          ? `${result.best.royalties - royalties} royalty points available above the played board.`
          : "There was no legal non-fouling arrangement for this draw."}
      </p>
      <div className="practice-review__compare">
        <BoardSummary
          label="Played"
          board={board}
          royalties={royalties}
          foul={seat?.fouled}
          stays={Boolean(seat?.fantasylandNextHand)}
        />
        {result.best && (
          <BoardSummary
            label="Highest royalties"
            board={result.best}
            royalties={result.best.royalties}
            stays={result.best.stays}
          />
        )}
      </div>
    </>
  );
}

export function PracticeReview({ state }: { state: RoomStateView }) {
  const [deviceSupported] = useState(supportsOnDevice);
  const [entries, setEntries] = useState<Record<string, ReviewEntry>>({});
  const [pending, setPending] = useState(deviceSupported);
  const [retrySeats, setRetrySeats] = useState<string[]>();
  const decisions = state.practiceReview;

  useEffect(() => {
    if (!deviceSupported || !decisions?.length) return;
    const controller = new AbortController();
    async function run() {
      for (const decision of decisions ?? []) {
        if (controller.signal.aborted) return;
        const id = decision.playerId ?? "";
        if (retrySeats && !retrySeats.includes(id)) continue;
        let entry: ReviewEntry;
        try {
          entry = { result: await solve(decision, controller.signal) };
        } catch (error) {
          entry = {
            error: error instanceof Error ? error.message : "On-device review could not run.",
          };
        }
        if (!controller.signal.aborted) setEntries((previous) => ({ ...previous, [id]: entry }));
      }
      if (!controller.signal.aborted) setPending(false);
    }
    void run();
    return () => controller.abort();
  }, [decisions, deviceSupported, retrySeats]);

  if (!decisions?.length) return null;
  const failed = Object.keys(entries).filter((id) => "error" in entries[id]!);
  return (
    <section className="practice-review" aria-labelledby="practice-review-title">
      <h2 id="practice-review-title">Solver review</h2>
      {!deviceSupported && <p role="status">This browser cannot run the on-device review.</p>}
      {pending && <p role="status">Analyzing completed moves…</p>}
      {deviceSupported &&
        decisions.map((decision) => {
          const seat = state.players?.find((player) => player.playerId === decision.playerId);
          const entry = entries[decision.playerId ?? ""];
          return (
            <article key={decision.playerId}>
              <h3>
                {seat?.displayName} ·{" "}
                {decision.fantasyland ? "Fantasyland royalties" : "Final street"}
              </h3>
              {entry &&
                ("error" in entry ? (
                  <p role="alert">{entry.error}</p>
                ) : "best" in entry.result ? (
                  <FantasylandReview decision={decision} result={entry.result} state={state} />
                ) : (
                  <FinalStreetReview decision={decision} result={entry.result} />
                ))}
            </article>
          );
        })}
      {!pending && failed.length > 0 && (
        <button
          type="button"
          onClick={() => {
            setPending(true);
            setRetrySeats(failed);
          }}
        >
          Retry review
        </button>
      )}
    </section>
  );
}
