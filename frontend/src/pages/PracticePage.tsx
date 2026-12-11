import { useEffect, useState } from "react";
import { Link, useParams } from "react-router-dom";
import { api, ApiError } from "../api/client";
import type { RoomStateView } from "../api/types";
import { clearSeat, loadSeat } from "../session";
import { GameBoard } from "../components/GameBoard";
import { Lobby } from "../components/Lobby";
import { HandResultView } from "../components/HandResultView";
import { PracticeReview } from "../components/PracticeReview";
import "./RoomPage.css";

export function PracticePage() {
  const { roomId = "" } = useParams();
  return <PracticeRoom key={roomId} roomId={roomId} />;
}

function PracticeRoom({ roomId }: { roomId: string }) {
  const [token] = useState(() => loadSeat(roomId)?.seatToken);
  const [state, setState] = useState<RoomStateView>();
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [theme] = useState(() => {
    try {
      return localStorage.getItem("ofc.lobby.theme") === "midnight" ? "midnight" : "felt";
    } catch {
      return "felt";
    }
  });

  useEffect(() => {
    if (!token) return;
    let active = true;
    api
      .getState(roomId, token)
      .then((room) => {
        if (active) setState(room);
      })
      .catch((cause: unknown) => {
        if (!active) return;
        if (cause instanceof ApiError && (cause.status === 401 || cause.status === 404))
          clearSeat(roomId);
        setError(cause instanceof ApiError ? cause.message : "Could not load this practice room.");
      });
    return () => {
      active = false;
    };
  }, [roomId, token]);

  function update(room: RoomStateView) {
    setNotice("");
    setState(room);
  }

  async function refreshTurn() {
    if (!token) return;
    try {
      setState(await api.getState(roomId, token));
      setNotice("The turn changed. The current seat is now shown.");
    } catch {
      setNotice("Could not reload this turn. Refresh the page to try again.");
    }
  }

  if (!token || error || (state && !state.practice)) {
    return (
      <main className="room-page">
        <h1>Practice room</h1>
        <p role="alert">{error || "Open this room in the browser that created it."}</p>
        <Link to="/">Back to OFC</Link>
      </main>
    );
  }
  if (!state)
    return (
      <main className="room-page">
        <p role="status">Loading practice room…</p>
      </main>
    );

  const actor = state.players?.find((player) => player.playerId === state.currentActor);
  return (
    <main className={`room-page room-page--${theme}`}>
      <header className="room-page__header">
        <div>
          <h1>Two-seat practice</h1>
          {actor && (
            <p role="status">
              Playing as {actor.displayName}
              {actor.fantasyland ? " · Fantasyland" : ""}
            </p>
          )}
        </div>
        <Link to="/">Back to OFC</Link>
      </header>
      {notice && <p role="status">{notice}</p>}
      {state.status === "WAITING" && (
        <Lobby state={state} seatToken={token} onStateUpdate={update} />
      )}
      {state.status === "IN_PROGRESS" && (
        <GameBoard
          key={`${state.version}:${state.currentActor}`}
          state={state}
          seatToken={token}
          onStateUpdate={update}
          onStaleTurn={refreshTurn}
        />
      )}
      {state.status === "HAND_COMPLETE" && state.lastHandResult && (
        <>
          <HandResultView
            state={state}
            result={state.lastHandResult}
            seatToken={token}
            onStateUpdate={update}
          />
          {state.solverFeedback && <PracticeReview key={state.version} state={state} />}
        </>
      )}
    </main>
  );
}
