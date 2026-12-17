/**
 * Stereo PCM ring buffer between the network and the audio output.
 * Waits until `targetMs` is buffered before playing; on underrun plays silence and re-primes;
 * if more than MAX_MS piles up (late burst), drops the oldest audio down to `targetMs`.
 */
const MAX_MS = 120;

export class JitterBuffer {
  private l: Float32Array;
  private r: Float32Array;
  private read = 0;
  private size = 0;
  private playing = false;
  private lastPushEndUs = 0;

  constructor(private sampleRate: number, private targetMs: number, capacityMs = 1000) {
    const cap = Math.ceil((sampleRate * capacityMs) / 1000);
    this.l = new Float32Array(cap);
    this.r = new Float32Array(cap);
  }

  get bufferedMs(): number {
    return (this.size * 1000) / this.sampleRate;
  }

  /** Presentation time of the next sample that will be played. */
  get headPtsUs(): number {
    return this.lastPushEndUs - Math.round((this.size * 1e6) / this.sampleRate);
  }

  push(pcm: Int16Array, ptsUs: number) {
    const frames = pcm.length >> 1;
    const cap = this.l.length;
    for (let i = 0; i < frames; i++) {
      if (this.size === cap) this.drop(1);
      const w = (this.read + this.size) % cap;
      this.l[w] = pcm[2 * i] / 32768;
      this.r[w] = pcm[2 * i + 1] / 32768;
      this.size++;
    }
    this.lastPushEndUs = ptsUs + Math.round((frames * 1e6) / this.sampleRate);
    if (this.bufferedMs > MAX_MS) {
      this.drop(this.size - Math.round((this.targetMs * this.sampleRate) / 1000));
    }
  }

  pull(out: Float32Array[]) {
    const n = out[0].length;
    if (!this.playing) {
      if (this.bufferedMs >= this.targetMs && this.size > 0) this.playing = true;
      else {
        out[0].fill(0);
        out[1]?.fill(0);
        return;
      }
    }
    const cap = this.l.length;
    const avail = Math.min(n, this.size);
    for (let i = 0; i < avail; i++) {
      const p = (this.read + i) % cap;
      out[0][i] = this.l[p];
      if (out[1]) out[1][i] = this.r[p];
    }
    this.drop(avail);
    if (avail < n) {
      out[0].fill(0, avail);
      out[1]?.fill(0, avail);
      this.playing = false;
    }
  }

  private drop(frames: number) {
    const k = Math.max(0, Math.min(frames, this.size));
    this.read = (this.read + k) % this.l.length;
    this.size -= k;
  }
}
