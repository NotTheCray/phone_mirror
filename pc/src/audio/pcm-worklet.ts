// AudioWorkletProcessor: plays PCM pushed from the main thread through a JitterBuffer.
import { JitterBuffer } from "./jitterBuffer";

declare const sampleRate: number;
declare function registerProcessor(name: string, ctor: unknown): void;
declare class AudioWorkletProcessor {
  readonly port: MessagePort;
}

class PcmPlayer extends AudioWorkletProcessor {
  private jb = new JitterBuffer(sampleRate, 50);
  private blocks = 0;

  constructor() {
    super();
    this.port.onmessage = (e: MessageEvent<{ pcm: Int16Array; ptsUs: number }>) => {
      this.jb.push(e.data.pcm, e.data.ptsUs);
    };
  }

  process(_inputs: Float32Array[][], outputs: Float32Array[][]): boolean {
    this.jb.pull(outputs[0]);
    if (++this.blocks % 8 === 0) {
      this.port.postMessage({ headPtsUs: this.jb.headPtsUs, bufferedMs: this.jb.bufferedMs });
    }
    return true;
  }
}

registerProcessor("pcm-player", PcmPlayer);
