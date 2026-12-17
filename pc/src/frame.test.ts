import { describe, expect, it } from "vitest";
import { parseFrame, T } from "./frame";

describe("parseFrame", () => {
  it("parses the 14-byte header", () => {
    const b = new Uint8Array([0x12, 1, 0, 0, 0, 0, 0, 0, 0x03, 0xe8, 0, 0, 0, 2, 0xaa, 0xbb]);
    const f = parseFrame(b.buffer);
    expect(f).toEqual({ type: T.VIDEO_FRAME, flags: 1, ptsUs: 1000, payload: new Uint8Array([0xaa, 0xbb]) });
  });
});
