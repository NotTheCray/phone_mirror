import { describe, expect, it } from "vitest";
import { JitterBuffer } from "./jitterBuffer";

const SR = 48000;
/** n ms of constant stereo samples */
const chunk = (ms: number, value = 8192) => new Int16Array((SR / 1000) * ms * 2).fill(value);
const out = (n = 128) => [new Float32Array(n), new Float32Array(n)];

describe("JitterBuffer", () => {
  it("primes to 50ms before output", () => {
    const jb = new JitterBuffer(SR, 50);
    jb.push(chunk(40), 0);
    const o = out();
    jb.pull(o);
    expect(o[0].every((v) => v === 0)).toBe(true);
    jb.push(chunk(20), 40_000);
    jb.pull(o);
    expect(o[0][0]).toBeCloseTo(0.25);
    expect(jb.bufferedMs).toBeCloseTo(60 - (2 * 128 * 1000) / SR + (128 * 1000) / SR, 0);
  });

  it("underrun outputs silence then re-primes", () => {
    const jb = new JitterBuffer(SR, 50);
    jb.push(chunk(50), 0);
    const big = out(2400 + 100); // 52 ms requested, only 50 ms there
    jb.pull(big);
    expect(big[0][2399]).toBeCloseTo(0.25);
    expect(big[0][2400]).toBe(0);
    jb.push(chunk(10), 50_000);
    const o = out();
    jb.pull(o);
    expect(o[0].every((v) => v === 0)).toBe(true); // priming again (10 ms < 50 ms)
  });

  it("drops oldest above 120ms", () => {
    const jb = new JitterBuffer(SR, 50);
    jb.push(chunk(100, 100), 0);
    jb.push(chunk(30, 200), 100_000);
    expect(jb.bufferedMs).toBeCloseTo(50, 0);
    const o = out();
    jb.pull(o);
    // what remains is the newest 50 ms: 20 ms of value 100, then 30 ms of value 200
    expect(o[0][0]).toBeCloseTo(100 / 32768);
  });

  it("converts s16 interleaved to float planar", () => {
    const jb = new JitterBuffer(SR, 0);
    const pcm = new Int16Array(2 * 10);
    for (let i = 0; i < 10; i++) { pcm[2 * i] = 16384; pcm[2 * i + 1] = -16384; }
    jb.push(pcm, 0);
    const o = out(10);
    jb.pull(o);
    expect(o[0][0]).toBeCloseTo(0.5);
    expect(o[1][0]).toBeCloseTo(-0.5);
  });

  it("reports the pts of the next sample to play", () => {
    const jb = new JitterBuffer(SR, 0);
    jb.push(chunk(10), 1_000_000);
    jb.pull(out(240)); // 5 ms
    expect(jb.headPtsUs).toBe(1_005_000);
  });
});
