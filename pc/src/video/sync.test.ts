import { describe, expect, it } from "vitest";
import { frameReady } from "./sync";

describe("frameReady", () => {
  it("shows frames when there is no audio clock", () => expect(frameReady(5_000_000, null)).toBe(true));
  it("holds frames that are ahead of the audio", () => expect(frameReady(1_060_000, 1_000_000)).toBe(false));
  it("shows frames within the lead window", () => expect(frameReady(1_015_000, 1_000_000)).toBe(true));
  it("shows late frames", () => expect(frameReady(900_000, 1_000_000)).toBe(true));
  it("ignores sync when clocks are far apart", () => expect(frameReady(2_000_000, 1_000_000)).toBe(true));
});
