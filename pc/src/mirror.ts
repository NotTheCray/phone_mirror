import { Channel, invoke } from "@tauri-apps/api/core";
import { getCurrentWindow, LogicalSize } from "@tauri-apps/api/window";
import { parseFrame, T } from "./frame";
import { MirrorDecoder } from "./video/decoder";

const canvas = document.getElementById("screen") as HTMLCanvasElement;
const ctx = canvas.getContext("2d", { alpha: false, desynchronized: true })!;
const win = getCurrentWindow();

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
});

const channel = new Channel<ArrayBuffer>();
channel.onmessage = (buf) => {
  const f = parseFrame(buf);
  if (f.type >= T.VIDEO_FORMAT && f.type <= T.VIDEO_FRAME) decoder.onFrame(f.type, f.flags, f.ptsUs, f.payload);
};
void invoke("attach_stream", { channel });
