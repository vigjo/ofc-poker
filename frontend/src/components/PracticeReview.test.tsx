import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import type { RoomStateView } from "../api/types";
import { PracticeReview } from "./PracticeReview";
import {
  analyzeFantasylandOnDevice,
  analyzeOnDevice,
  supportsOnDevice,
} from "../../../solver/web/src/solver-client";

vi.mock("../../../solver/web/src/solver-client", () => ({
  supportsOnDevice: vi.fn(),
  analyzeOnDevice: vi.fn(),
  analyzeFantasylandOnDevice: vi.fn(),
}));

const state: RoomStateView = {
  players: [
    { playerId: "first", displayName: "Seat 1" },
    { playerId: "second", displayName: "Seat 2" },
  ],
  practiceReview: [
    { playerId: "first", draw: ["Ah", "Kh", "Qh"] },
    { playerId: "second", fantasyland: true },
  ],
};

beforeEach(() => {
  vi.resetAllMocks();
});

describe("PracticeReview", () => {
  it("skips analysis in unsupported browsers", () => {
    vi.mocked(supportsOnDevice).mockReturnValue(false);
    render(<PracticeReview state={state} />);
    expect(screen.getByRole("status")).toHaveTextContent(
      "This browser cannot run the on-device review.",
    );
    expect(screen.queryByRole("button", { name: "Retry review" })).toBeNull();
    expect(analyzeOnDevice).not.toHaveBeenCalled();
    expect(analyzeFantasylandOnDevice).not.toHaveBeenCalled();
  });

  it("reviews seats sequentially and retries only the failed solve", async () => {
    vi.mocked(supportsOnDevice).mockReturnValue(true);
    vi.mocked(analyzeOnDevice)
      .mockRejectedValueOnce(new Error("Worker startup failed"))
      .mockResolvedValue({
        actionOrder: "second",
        model: "completed-opponent-board",
        outcomes: 1,
        moves: [],
      });
    vi.mocked(analyzeFantasylandOnDevice).mockResolvedValue({ best: null, partitions: 72_072 });
    const fetch = vi.spyOn(window, "fetch");
    try {
      const user = userEvent.setup();
      render(<PracticeReview state={state} />);
      expect(await screen.findByRole("alert")).toHaveTextContent("Worker startup failed");
      expect(vi.mocked(analyzeOnDevice).mock.invocationCallOrder[0]).toBeLessThan(
        vi.mocked(analyzeFantasylandOnDevice).mock.invocationCallOrder[0]!,
      );
      await user.click(await screen.findByRole("button", { name: "Retry review" }));
      await waitFor(() => expect(screen.queryByRole("alert")).toBeNull());
      expect(analyzeOnDevice).toHaveBeenCalledTimes(2);
      expect(analyzeFantasylandOnDevice).toHaveBeenCalledTimes(1);
      expect(fetch).not.toHaveBeenCalled();
    } finally {
      fetch.mockRestore();
    }
  });
});
