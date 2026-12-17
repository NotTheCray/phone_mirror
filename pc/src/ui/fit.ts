/** Window sizing for the mirror window, in logical pixels. Mirrors initial_size() in mirror_window.rs. */
export interface Size { width: number; height: number }

const TITLE_BAR = 32;

/** As tall as the screen's work area (minus the title bar), never wider than 90 % of it. */
export function fitToScreen(picW: number, picH: number, screen: Size): Size {
  const aspect = picW / Math.max(1, picH);
  let h = screen.height - TITLE_BAR;
  let w = h * aspect;
  if (w > screen.width * 0.9) {
    w = screen.width * 0.9;
    h = w / aspect;
  }
  return { width: Math.round(w), height: Math.round(h) };
}

/**
 * New window size for a new picture format. When the phone rotates the window is refitted to the
 * screen (`moved`: place it again); otherwise the user's window height is kept.
 */
export function fitOnFormat(cur: Size, picW: number, picH: number, screen: Size): Size & { moved: boolean } {
  const rotated = cur.width > cur.height !== picW > picH;
  if (rotated) return { ...fitToScreen(picW, picH, screen), moved: true };
  return { width: Math.round((cur.height * picW) / picH), height: cur.height, moved: false };
}
