import { describe, expect, it, vi } from "vitest";
import { MirrorDecoder, type DecoderLike } from "./decoder";
import { T } from "../frame";

const KEY = 1;
const SPS_CFG = new Uint8Array([0, 0, 0, 1, 0x67, 0x64, 0x00, 0x28, 0xac, 0, 0, 0, 1, 0x68, 0xee]);
const json = (o: unknown) => new TextEncoder().encode(JSON.stringify(o));

function setup() {
  const decoders: (DecoderLike & { configs: any[]; chunks: any[]; output: (f: any) => void })[] = [];
  const errors: ((e: unknown) => void)[] = [];
  let queue = 0;
  const ticks: (() => void)[] = [];
  const drawn: any[] = [];
  const requestKeyframe = vi.fn();
  const onFormat = vi.fn();
  const dec = new MirrorDecoder({
    factory: (output, error) => {
      errors.push(error);
      const d: any = {
        configs: [], chunks: [], output, state: "unconfigured",
        configure(c: any) { this.configs.push(c); this.state = "configured"; },
        decode(c: any) { this.chunks.push(c); },
        close: vi.fn(function (this: any) { this.state = "closed"; }),
        get decodeQueueSize() { return queue; },
      };
      decoders.push(d);
      return d;
    },
    makeChunk: (init) => init as unknown as EncodedVideoChunk,
    schedule: (cb) => ticks.push(cb),
    draw: (f) => drawn.push(f),
    requestKeyframe,
    onFormat,
  });
  const frame = (key: boolean, pts: number) =>
    dec.onFrame(T.VIDEO_FRAME, key ? KEY : 0, pts, new Uint8Array([0, 0, 0, 1, key ? 0x65 : 0x41]));
  return { dec, errors, decoders, drawn, ticks, requestKeyframe, onFormat, frame, setQueue: (n: number) => (queue = n) };
}

describe("MirrorDecoder", () => {
  it("configures on first VIDEO_CONFIG", () => {
    const s = setup();
    s.dec.onFrame(T.VIDEO_FORMAT, 0, 0, json({ width: 576, height: 1248 }));
    s.dec.onFrame(T.VIDEO_CONFIG, 0, 0, SPS_CFG);
    expect(s.onFormat).toHaveBeenCalledWith(576, 1248);
    expect(s.decoders[0].configs[0]).toMatchObject({ codec: "avc1.640028", optimizeForLatency: true, hardwareAcceleration: "prefer-hardware" });
    expect(s.decoders[0].configs[0].description).toBeUndefined();
  });

  it("drops delta frames before first keyframe and prepends config to the keyframe", () => {
    const s = setup();
    s.dec.onFrame(T.VIDEO_FORMAT, 0, 0, json({ width: 576, height: 1248 }));
    s.dec.onFrame(T.VIDEO_CONFIG, 0, 0, SPS_CFG);
    s.frame(false, 1);
    s.frame(true, 2);
    s.frame(false, 3);
    const chunks = s.decoders[0].chunks;
    expect(chunks.map((c: any) => [c.type, c.timestamp])).toEqual([["key", 2], ["delta", 3]]);
    expect(chunks[0].data.length).toBe(SPS_CFG.length + 5);
  });

  it("reconfigures on new VIDEO_FORMAT and waits for keyframe", () => {
    const s = setup();
    s.dec.onFrame(T.VIDEO_FORMAT, 0, 0, json({ width: 576, height: 1248 }));
    s.dec.onFrame(T.VIDEO_CONFIG, 0, 0, SPS_CFG);
    s.frame(true, 1);
    s.dec.onFrame(T.VIDEO_FORMAT, 0, 0, json({ width: 1248, height: 576 }));
    s.dec.onFrame(T.VIDEO_CONFIG, 0, 0, SPS_CFG);
    s.frame(false, 2);
    s.frame(true, 3);
    expect(s.onFormat).toHaveBeenLastCalledWith(1248, 576);
    expect(s.decoders[0].close).toHaveBeenCalled();
    expect(s.decoders[1].chunks.map((c: any) => c.timestamp)).toEqual([3]);
  });

  it("requests keyframe when queue backs up", () => {
    const s = setup();
    s.dec.onFrame(T.VIDEO_FORMAT, 0, 0, json({ width: 576, height: 1248 }));
    s.dec.onFrame(T.VIDEO_CONFIG, 0, 0, SPS_CFG);
    s.frame(true, 1);
    s.setQueue(4);
    s.frame(false, 2);
    s.frame(false, 3);
    expect(s.requestKeyframe).toHaveBeenCalledTimes(1);
    expect(s.decoders[0].chunks.map((c: any) => c.timestamp)).toEqual([1]);
    s.setQueue(0);
    s.frame(true, 4);
    expect(s.decoders[0].chunks.map((c: any) => c.timestamp)).toEqual([1, 4]);
  });

  it("draws only newest frame per animation tick", () => {
    const s = setup();
    s.dec.onFrame(T.VIDEO_FORMAT, 0, 0, json({ width: 576, height: 1248 }));
    s.dec.onFrame(T.VIDEO_CONFIG, 0, 0, SPS_CFG);
    const mk = (n: number) => ({ n, timestamp: n, close: vi.fn() });
    const a = mk(1), b = mk(2);
    s.decoders[0].output(a);
    s.decoders[0].output(b);
    expect(a.close).toHaveBeenCalled();
    s.ticks.forEach((t) => t());
    expect(s.drawn).toEqual([b]);
    expect(b.close).toHaveBeenCalled();
  });

  it("never holds a decoded frame back (no A/V hold)", () => {
    const s = setup();
    s.dec.onFrame(T.VIDEO_FORMAT, 0, 0, json({ width: 576, height: 1248 }));
    s.dec.onFrame(T.VIDEO_CONFIG, 0, 0, SPS_CFG);
    const f = { timestamp: 1, close: vi.fn() };
    s.decoders[0].output(f);
    s.ticks.forEach((t) => t());
    expect(s.drawn).toEqual([f]);
  });

  it("recovers from a decoder error at the next keyframe without a new config", async () => {
    const s = setup();
    s.dec.onFrame(T.VIDEO_FORMAT, 0, 0, json({ width: 576, height: 1248 }));
    s.dec.onFrame(T.VIDEO_CONFIG, 0, 0, SPS_CFG);
    s.frame(true, 1);
    s.errors[0](new Error("decode failed"));
    await Promise.resolve();
    expect(s.requestKeyframe).toHaveBeenCalled();
    s.frame(false, 2);
    s.frame(true, 3);
    expect(s.decoders.length).toBe(2);
    expect(s.decoders[1].configs[0].codec).toBe("avc1.640028");
    expect(s.decoders[1].chunks.map((c: any) => c.timestamp)).toEqual([3]);
  });
});
