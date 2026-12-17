import { FLAG_KEYFRAME, parseJson, T } from "../frame";
import { codecStringFromSps, findSps } from "./codecString";

export interface DecoderLike {
  configure(c: VideoDecoderConfig): void;
  decode(c: EncodedVideoChunk): void;
  close(): void;
  readonly decodeQueueSize: number;
  readonly state: string;
}

export interface DrawableFrame {
  timestamp: number;
  close(): void;
}

export interface DecoderDeps {
  factory: (output: (f: any) => void, error: (e: unknown) => void) => DecoderLike;
  makeChunk: (init: EncodedVideoChunkInit) => EncodedVideoChunk;
  schedule: (cb: () => void) => void;
  draw: (f: any) => void;
  requestKeyframe: () => void;
  onFormat: (width: number, height: number) => void;
}

const MAX_QUEUE = 3;

/**
 * WebCodecs H.264 (Annex-B) decoder that always renders the newest frame immediately.
 * No A/V hold: video is never delayed to wait for audio (latency first; audio buffer is kept small).
 */
export class MirrorDecoder {
  private decoder: DecoderLike | null = null;
  private codec = "";
  private config: Uint8Array | null = null;
  private needReconfigure = true;
  private waitingKey = true;
  private pending: DrawableFrame | null = null;
  private tickScheduled = false;

  constructor(private deps: DecoderDeps) {}

  onFrame(type: number, flags: number, ptsUs: number, payload: Uint8Array) {
    switch (type) {
      case T.VIDEO_FORMAT: {
        const f = parseJson<{ width: number; height: number }>(payload);
        this.needReconfigure = true;
        this.waitingKey = true;
        this.deps.onFormat(f.width, f.height);
        break;
      }
      case T.VIDEO_CONFIG: {
        this.config = payload.slice();
        const sps = findSps(this.config);
        const codec = sps ? codecStringFromSps(sps) : "avc1.42E01F";
        if (this.needReconfigure || codec !== this.codec || !this.decoder) this.configure(codec);
        break;
      }
      case T.VIDEO_FRAME:
        this.decodeFrame((flags & FLAG_KEYFRAME) !== 0, ptsUs, payload);
        break;
    }
  }

  private configure(codec: string) {
    this.decoder?.close();
    this.decoder = this.deps.factory(
      (f) => this.onOutput(f),
      () => {
        // decoder error: fresh decoder with the cached config, resume at the next keyframe
        queueMicrotask(() => {
          this.configure(this.codec);
          this.deps.requestKeyframe();
        });
      },
    );
    this.decoder.configure({ codec, optimizeForLatency: true, hardwareAcceleration: "prefer-hardware" });
    this.codec = codec;
    this.needReconfigure = false;
    this.waitingKey = true;
  }

  private decodeFrame(key: boolean, ptsUs: number, payload: Uint8Array) {
    const d = this.decoder;
    if (!d || d.state !== "configured" || this.needReconfigure) return;
    if (this.waitingKey && !key) return;
    if (!key && d.decodeQueueSize > MAX_QUEUE) {
      this.waitingKey = true;
      this.deps.requestKeyframe();
      return;
    }
    let data = payload;
    if (key && this.config) {
      data = new Uint8Array(this.config.length + payload.length);
      data.set(this.config, 0);
      data.set(payload, this.config.length);
    }
    this.waitingKey = false;
    d.decode(this.deps.makeChunk({ type: key ? "key" : "delta", timestamp: ptsUs, data }));
  }

  private onOutput(f: DrawableFrame) {
    this.pending?.close();
    this.pending = f;
    this.scheduleTick();
  }

  private scheduleTick() {
    if (this.tickScheduled) return;
    this.tickScheduled = true;
    this.deps.schedule(() => {
      this.tickScheduled = false;
      const f = this.pending;
      if (!f) return;
      this.pending = null;
      this.deps.draw(f);
      f.close();
    });
  }

  close() {
    this.pending?.close();
    this.pending = null;
    this.decoder?.close();
    this.decoder = null;
  }
}
