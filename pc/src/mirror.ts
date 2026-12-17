import { Channel, invoke } from "@tauri-apps/api/core";
import { getCurrentWindow, LogicalSize } from "@tauri-apps/api/window";
import { parseFrame, parseJson, T } from "./frame";
import { MirrorDecoder } from "./video/decoder";
import { AudioPlayer } from "./audio/player";
import { frameReady } from "./video/sync";
import { createToolbar } from "./ui/toolbar";
import { listen } from "@tauri-apps/api/event";

const canvas = document.getElementById("screen") as HTMLCanvasElement;
const ctx = canvas.getContext("2d", { alpha: false, desynchronized: true })!;
const win = getCurrentWindow();
export const audio = new AudioPlayer();

export const sendControl = (control: Record<string, unknown>) => invoke<boolean>("send_control", { control });

async function fitWindow(width: number, height: number) {
  const scale = await win.scaleFactor();
  const inner = (await win.innerSize()).toLogical(scale);
  const h = inner.height;
  const w = Math.round((h * width) / height);
  await win.setSize(new LogicalSize(w, h));
}

const decoder = new MirrorDecoder({
  factory: (output, error) => new VideoDecoder({ output, error }),
  makeChunk: (init) => new EncodedVideoChunk(init),
  schedule: (cb) => requestAnimationFrame(cb),
  draw: (f: VideoFrame) => {
    if (canvas.width !== f.displayWidth || canvas.height !== f.displayHeight) {
      canvas.width = f.displayWidth;
      canvas.height = f.displayHeight;
    }
    ctx.drawImage(f, 0, 0);
  },
  requestKeyframe: () => void sendControl({ cmd: "requestKeyframe" }),
  onFormat: (w, h) => {
    canvas.width = w;
    canvas.height = h;
    void fitWindow(w, h);
  },
  ready: (f) => frameReady(f.timestamp, audio.audioClockUs()),
});

const channel = new Channel<ArrayBuffer>();
channel.onmessage = (buf) => {
  const f = parseFrame(buf);
  if (f.type >= T.VIDEO_FORMAT && f.type <= T.VIDEO_FRAME) decoder.onFrame(f.type, f.flags, f.ptsUs, f.payload);
  else if (f.type === T.AUDIO_FRAME) {
    // copy: the payload view must be 2-byte aligned and transferable
    const pcm = new Int16Array(f.payload.byteLength >> 1);
    new Uint8Array(pcm.buffer).set(f.payload);
    audio.push(pcm, f.ptsUs);
  } else if (f.type === T.CONTROL) {
    const c = parseJson<{ cmd: string; visible?: boolean }>(f.payload);
    if (c.cmd === "visibility") document.getElementById("paused")!.hidden = c.visible !== false;
  }
};
void invoke("attach_stream", { channel });

const recorder = createToolbar({ canvas, recordAudio: audio.recordTap.stream, sendControl });
void listen("session-end", () => void recorder.onSessionEnd());
