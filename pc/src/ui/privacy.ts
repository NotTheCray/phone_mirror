import { LOCK_PATH } from "./icons";

/**
 * Private-app mode: the phone sent CONTROL {"cmd":"privacy","on":true}. The picture is replaced
 * by a cover painted onto the canvas itself, so recordings and window shares show it too.
 */
export class PrivacyScreen {
  private on = false;
  constructor(private readonly cover: () => void) {}

  set(on: boolean) {
    this.on = on;
    if (on) this.cover();
  }

  /** Decoder output arriving after the switch must not paint over the cover. */
  mayDraw() {
    return !this.on;
  }

  /** Changing canvas width/height clears it; paint the cover again if needed. */
  onCanvasReset() {
    if (this.on) this.cover();
  }
}

/** Black canvas with a lock and "Private App" in the middle. */
export function paintCover(canvas: HTMLCanvasElement) {
  const ctx = canvas.getContext("2d")!;
  const { width: w, height: h } = canvas;
  ctx.fillStyle = "#000";
  ctx.fillRect(0, 0, w, h);
  const size = Math.round(Math.min(w, h) * 0.06);
  ctx.fillStyle = "#e6e6e6";
  ctx.textAlign = "center";
  ctx.textBaseline = "middle";
  ctx.save();
  ctx.translate(w / 2 - size * 1.2, h / 2 - size * 2.6);
  ctx.scale((size * 2.4) / 24, (size * 2.4) / 24); // the icon is drawn on a 24 x 24 grid
  ctx.fill(new Path2D(LOCK_PATH), "evenodd");
  ctx.restore();
  ctx.font = `600 ${size}px "Segoe UI", sans-serif`;
  ctx.fillText("Private App", w / 2, h / 2 + size * 0.6);
}
