import { execFileSync } from "node:child_process";
import { expect, test } from "@playwright/test";
import { createRoom, joinRoom, playTurnIfActive, startGame, waitForActivePage } from "./helpers";

test.skip(!process.env.PLAYWRIGHT_OFC_BASE, "Requires the CI Lightsail stack");

test("seats reconnect to the persisted hand after a backend replacement", async ({
  browser,
  baseURL,
}) => {
  test.setTimeout(120_000);
  const hostContext = await browser.newContext({ baseURL });
  const guestContext = await browser.newContext({ baseURL });
  try {
    const host = await hostContext.newPage();
    const guest = await guestContext.newPage();
    const roomId = await createRoom(host, "Host");
    await joinRoom(guest, roomId, "Guest");
    await startGame(host);
    const active = await waitForActivePage([host, guest]);
    await playTurnIfActive(active);
    const turn = await waitForActivePage([host, guest]);
    const hand = turn.locator(".game-board__hand-cards");
    const before = await hand.locator("button").allTextContents();
    const seat = () => turn.evaluate((id) => localStorage.getItem("ofc:seat:" + id), roomId);
    const credentials = await seat();
    expect(credentials).toBeTruthy();

    execFileSync(
      "docker",
      [
        "compose",
        "up",
        "-d",
        "--no-deps",
        "--force-recreate",
        "--wait",
        "--wait-timeout",
        "60",
        "backend",
      ],
      { timeout: 75_000, stdio: "inherit" },
    );

    const websocket = turn.waitForEvent("websocket", {
      predicate: (socket) => socket.url().includes("/ofc/ws/"),
    });
    await turn.reload();
    await websocket;
    await expect(hand.locator("button")).toHaveText(before);
    expect(await seat()).toBe(credentials);
    await playTurnIfActive(turn);
    await expect((turn === host ? guest : host).locator(".game-board")).toBeVisible();
  } finally {
    await hostContext.close();
    await guestContext.close();
  }
});

test("practice rooms can be reopened from the same browser", async ({ page }) => {
  await page.goto("./");
  await page.getByLabel("Display name").fill("Practice");
  await page.getByLabel("Play both seats").check();
  await page.getByRole("button", { name: "Create practice room" }).click();
  await expect(page).toHaveURL(/\/practice\/[A-Z0-9]+$/);
  await page.getByRole("button", { name: "Start game" }).click();
  await expect(page.locator(".game-board")).toBeVisible();
  const roomUrl = page.url();
  await page.goto("./");
  await page.getByRole("link", { name: "Resume practice" }).click();
  await expect(page).toHaveURL(roomUrl);
  await expect(page.locator(".game-board")).toBeVisible();
});

test("the served solver ranks moves using Wasm", async ({ page }) => {
  await page.goto("./solver/");
  const moves = page.getByRole("group", { name: "Ranked moves" }).getByRole("button");
  const wasm = page.waitForResponse((r) => r.url().endsWith("/ofc-study.wasm"));
  await page.getByRole("button", { name: "Analyze spot" }).click();
  await expect(moves).toHaveCount(6);
  expect((await wasm).status()).toBe(200);
  expect((await page.request.post("./solver/api/v1/analyze", { data: {} })).status()).toBe(404);
});
