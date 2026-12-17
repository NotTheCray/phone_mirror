/**
 * A/V sync: a video frame is shown once the audio clock has reached it (within LEAD_US).
 * If the clocks are far apart (> MAX_HOLD_US, e.g. no audio playing), show immediately.
 */
export const LEAD_US = 20_000;
export const MAX_HOLD_US = 150_000;

export function frameReady(frameUs: number, audioUs: number | null): boolean {
  if (audioUs === null) return true;
  const ahead = frameUs - audioUs;
  return ahead <= LEAD_US || ahead > MAX_HOLD_US;
}
