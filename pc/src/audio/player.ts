import workletUrl from "./pcm-worklet.ts?worker&url";

/** Low-latency playback of the phone audio. Also provides the audio clock for A/V sync. */
export class AudioPlayer {
  readonly ctx = new AudioContext({ latencyHint: "interactive", sampleRate: 48000 });
  /** Recording tap: everything the user hears. */
  readonly recordTap: MediaStreamAudioDestinationNode;
  private node: AudioWorkletNode | null = null;
  private queued: { pcm: Int16Array; ptsUs: number }[] = [];
  private clock: { ptsUs: number; at: number } | null = null;

  constructor() {
    this.recordTap = this.ctx.createMediaStreamDestination();
    void this.init();
  }

  private async init() {
    await this.ctx.audioWorklet.addModule(workletUrl);
    const node = new AudioWorkletNode(this.ctx, "pcm-player", { outputChannelCount: [2] });
    node.port.onmessage = (e: MessageEvent<{ headPtsUs: number }>) => {
      this.clock = { ptsUs: e.data.headPtsUs, at: this.ctx.currentTime };
    };
    node.connect(this.ctx.destination);
    node.connect(this.recordTap);
    this.node = node;
    for (const q of this.queued) this.push(q.pcm, q.ptsUs);
    this.queued = [];
    if (this.ctx.state !== "running") void this.ctx.resume();
  }

  push(pcm: Int16Array, ptsUs: number) {
    if (!this.node) {
      if (this.queued.length < 20) this.queued.push({ pcm, ptsUs });
      return;
    }
    this.node.port.postMessage({ pcm, ptsUs }, [pcm.buffer]);
  }

  /** Phone-clock time (µs) of the sound coming out of the speakers right now, or null if unknown. */
  audioClockUs(): number | null {
    if (!this.clock) return null;
    const latency = (this.ctx.outputLatency || this.ctx.baseLatency || 0) * 1e6;
    return this.clock.ptsUs + (this.ctx.currentTime - this.clock.at) * 1e6 - latency;
  }

  close() {
    void this.ctx.close();
  }
}
