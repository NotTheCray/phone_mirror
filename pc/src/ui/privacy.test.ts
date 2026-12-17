import { describe, expect, it, vi } from "vitest";
import { PrivacyScreen } from "./privacy";

describe("PrivacyScreen", () => {
  it("covers the picture as soon as a private app opens", () => {
    const cover = vi.fn();
    const p = new PrivacyScreen(cover);
    expect(p.mayDraw()).toBe(true);
    p.set(true);
    expect(cover).toHaveBeenCalledTimes(1);
    expect(p.mayDraw()).toBe(false); // late decoder output must not paint over the cover
  });

  it("draws again when the private app is closed", () => {
    const p = new PrivacyScreen(vi.fn());
    p.set(true);
    p.set(false);
    expect(p.mayDraw()).toBe(true);
  });

  it("re-covers after a resize while private (canvas was cleared)", () => {
    const cover = vi.fn();
    const p = new PrivacyScreen(cover);
    p.set(true);
    p.onCanvasReset();
    expect(cover).toHaveBeenCalledTimes(2);
    p.set(false);
    p.onCanvasReset();
    expect(cover).toHaveBeenCalledTimes(2);
  });
});
