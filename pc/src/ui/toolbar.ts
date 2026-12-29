import { invoke } from "@tauri-apps/api/core";
import { getCurrentWindow } from "@tauri-apps/api/window";
import { icons } from "./icons";
import { Recorder } from "./recorder";

export interface ToolbarDeps {
  canvas: HTMLCanvasElement;
  recordAudio: MediaStream;
  sendControl: (c: Record<string, unknown>) => Promise<boolean>;
}

const PRESETS: [string, string][] = [
  ["sharp", "Scharf"],
  ["smooth", "Flüssig"],
  ["fast", "Schnell"],
  ["saver", "Sparsam"],
];

function el<K extends keyof HTMLElementTagNameMap>(tag: K, props: Record<string, unknown> = {}): HTMLElementTagNameMap[K] {
  return Object.assign(document.createElement(tag), props);
}

/** Icon button. The title doubles as the name for screen readers. */
function iconButton(title: string, icon: string) {
  const b = el("button", { title, ariaLabel: title });
  b.innerHTML = icon;
  return b;
}

/** Thin auto-hiding bar. It is HTML over the canvas, so it never appears in screenshots or recordings. */
export function createToolbar(deps: ToolbarDeps): Recorder {
  const win = getCurrentWindow();
  const bar = el("div", { id: "toolbar" });
  const toast = el("div", { id: "toast", hidden: true });

  let onTop = true;
  const pin = iconButton("Immer im Vordergrund", icons.pinOn);
  pin.classList.add("on");
  pin.onclick = async () => {
    onTop = !onTop;
    await win.setAlwaysOnTop(onTop);
    pin.classList.toggle("on", onTop);
    pin.innerHTML = onTop ? icons.pinOn : icons.pin;
  };

  const shot = iconButton("Screenshot", icons.camera);
  shot.onclick = () =>
    deps.canvas.toBlob(async (blob) => {
      if (!blob) return;
      const path = await invoke<string>("save_screenshot", new Uint8Array(await blob.arrayBuffer()));
      showToast(path);
    }, "image/png");

  const recorder = new Recorder({
    createRecorder: (stream) => {
      const mime = ["video/webm;codecs=vp9,opus", "video/webm;codecs=vp8,opus"].find((m) => MediaRecorder.isTypeSupported(m));
      return new MediaRecorder(stream, { mimeType: mime, videoBitsPerSecond: 8_000_000 });
    },
    begin: () => invoke<number>("recording_begin"),
    append: (id, chunk) => invoke("recording_append", chunk, { headers: { "x-recording-id": String(id) } }),
    end: (id) => invoke<string>("recording_end", { id }),
  });
  const rec = iconButton("Aufnahme starten", icons.record);
  const recTime = el("span", { className: "rec-time" });
  let timer = 0;
  rec.onclick = async () => {
    if (recorder.recording) {
      const path = await recorder.stop();
      clearInterval(timer);
      rec.classList.remove("rec");
      rec.innerHTML = icons.record;
      rec.title = rec.ariaLabel = "Aufnahme starten";
      recTime.textContent = "";
      if (path) showToast(path);
      return;
    }
    const stream = new MediaStream([...deps.canvas.captureStream(60).getVideoTracks(), ...deps.recordAudio.getAudioTracks()]);
    await recorder.start(stream);
    rec.classList.add("rec");
    rec.innerHTML = icons.stop;
    rec.title = rec.ariaLabel = "Aufnahme beenden";
    const t0 = Date.now();
    const tick = () => {
      const s = Math.floor((Date.now() - t0) / 1000);
      recTime.textContent = `${Math.floor(s / 60)}:${String(s % 60).padStart(2, "0")}`;
    };
    tick();
    timer = window.setInterval(tick, 1000);
  };

  const quality = el("select", { title: "Qualität" });
  for (const [key, label] of PRESETS) quality.append(el("option", { value: key, textContent: label }));
  quality.value = localStorage.getItem("preset") ?? "fast";
  quality.onchange = () => {
    localStorage.setItem("preset", quality.value);
    void deps.sendControl({ cmd: "setQuality", preset: quality.value });
  };

  const sound = el("select", { title: "Ton" });
  sound.append(el("option", { value: "both", textContent: "Ton: PC + Handy" }), el("option", { value: "pc_only", textContent: "Ton: nur PC" }));
  sound.value = localStorage.getItem("audioMode") ?? "both";
  sound.onchange = () => {
    localStorage.setItem("audioMode", sound.value);
    void deps.sendControl({ cmd: "setAudioMode", mode: sound.value });
  };

  bar.append(pin, shot, rec, recTime, el("span", { className: "spacer" }), quality, sound);
  document.body.append(bar, toast);

  function showToast(path: string) {
    toast.textContent = "Gespeichert – Klicken zum Öffnen";
    toast.hidden = false;
    toast.onclick = () => invoke("reveal", { path });
    window.setTimeout(() => (toast.hidden = true), 4000);
  }

  // auto-hide after 2 s without mouse movement
  let hideTimer = 0;
  const show = () => {
    bar.classList.add("visible");
    clearTimeout(hideTimer);
    hideTimer = window.setTimeout(() => bar.classList.remove("visible"), 2000);
  };
  document.addEventListener("mousemove", show);
  document.addEventListener("mouseleave", () => bar.classList.remove("visible"));

  return recorder;
}
