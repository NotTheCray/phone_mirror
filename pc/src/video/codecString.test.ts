import { describe, expect, it } from "vitest";
import { codecStringFromSps, findSps } from "./codecString";

describe("codecStringFromSps", () => {
  it("high profile level 4.0", () => {
    expect(codecStringFromSps(new Uint8Array([0x67, 0x64, 0x00, 0x28, 0xac]))).toBe("avc1.640028");
  });
  it("constrained baseline 3.1", () => {
    expect(codecStringFromSps(new Uint8Array([0x67, 0x42, 0xc0, 0x1f, 0x01]))).toBe("avc1.42C01F");
  });
  it("finds the SPS inside an Annex-B config buffer", () => {
    const cfg = new Uint8Array([0, 0, 0, 1, 0x67, 0x64, 0x00, 0x28, 0xac, 0, 0, 1, 0x68, 0xee]);
    expect(Array.from(findSps(cfg)!)).toEqual([0x67, 0x64, 0x00, 0x28, 0xac]);
  });
});
