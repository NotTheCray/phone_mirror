import { describe, expect, it, vi } from "vitest";
import { Recorder, type RecorderDeps } from "./recorder";

class FakeMediaRecorder {
  ondataavailable: ((e: { data: Blob }) => void) | null = null;
  onstop: (() => void) | null = null;
  state = "inactive";
  start = vi.fn(() => { this.state = "recording"; });
  stop = vi.fn(() => {
    this.state = "inactive";
    this.ondataavailable?.({ data: new Blob([new Uint8Array([9])]) });
    this.onstop?.();
  });
}

function deps() {
  const appended: number[][] = [];
  const mr = new FakeMediaRecorder();
  const d: RecorderDeps = {
    createRecorder: () => mr as unknown as MediaRecorder,
    begin: vi.fn(async () => 7),
    append: vi.fn(async (_id: number, b: Uint8Array) => { appended.push(Array.from(b)); }),
    end: vi.fn(async () => "C:/Videos/PhoneMirror/x.webm"),
  };
  return { d, mr, appended };
}

describe("Recorder", () => {
  it("streams chunks and finalizes on stop", async () => {
    const { d, mr, appended } = deps();
    const r = new Recorder(d);
    await r.start({} as MediaStream);
    expect(mr.start).toHaveBeenCalledWith(1000);
    mr.ondataavailable!({ data: new Blob([new Uint8Array([1, 2])]) });
    const path = await r.stop();
    expect(appended).toEqual([[1, 2], [9]]);
    expect(d.end).toHaveBeenCalledWith(7);
    expect(path).toBe("C:/Videos/PhoneMirror/x.webm");
    expect(r.recording).toBe(false);
  });

  it("stops and finalizes when session ends mid-recording", async () => {
    const { d, mr } = deps();
    const r = new Recorder(d);
    await r.start({} as MediaStream);
    await r.onSessionEnd();
    expect(mr.stop).toHaveBeenCalled();
    expect(d.end).toHaveBeenCalledTimes(1);
  });

  it("stop without recording is a no-op", async () => {
    const { d } = deps();
    expect(await new Recorder(d).stop()).toBeNull();
    expect(d.end).not.toHaveBeenCalled();
  });
});
