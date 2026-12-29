/** Texts of the PC windows. English is the fallback; the tray menu has its own list in src-tauri/src/i18n.rs. */
const en = {
  sharp: "Sharp",
  smooth: "Smooth",
  fast: "Fast",
  saver: "Data saver",
  alwaysOnTop: "Always on top",
  screenshot: "Screenshot",
  startRecording: "Start recording",
  stopRecording: "Stop recording",
  quality: "Quality",
  sound: "Sound",
  soundBoth: "Sound: PC + phone",
  soundPcOnly: "Sound: PC only",
  saved: "Saved – click to open",
  paused: "Paused – the shared app is not visible on the phone right now.",
  pairUnknown: "A phone wants to share its screen. Allow it?",
  pairNamed: "“{name}” wants to share its screen. Allow it?",
  allow: "Allow",
  deny: "Deny",
};

export type Texts = typeof en;

const de: Texts = {
  sharp: "Scharf",
  smooth: "Flüssig",
  fast: "Schnell",
  saver: "Sparsam",
  alwaysOnTop: "Immer im Vordergrund",
  screenshot: "Screenshot",
  startRecording: "Aufnahme starten",
  stopRecording: "Aufnahme beenden",
  quality: "Qualität",
  sound: "Ton",
  soundBoth: "Ton: PC + Handy",
  soundPcOnly: "Ton: nur PC",
  saved: "Gespeichert – Klicken zum Öffnen",
  paused: "Pausiert – die geteilte App ist auf dem Handy gerade nicht sichtbar.",
  pairUnknown: "Ein Handy möchte seinen Bildschirm teilen. Zulassen?",
  pairNamed: "„{name}“ möchte seinen Bildschirm teilen. Zulassen?",
  allow: "Zulassen",
  deny: "Ablehnen",
};

/** Language code to texts. Add a new language here and in src-tauri/src/i18n.rs. */
const languages: Record<string, Texts> = { en, de };

/** "de-AT" → "de"; unknown languages → "en". */
export function pickLanguage(locale: string): string {
  const code = locale.toLowerCase().split("-")[0];
  return code in languages ? code : "en";
}

export function textsFor(locale: string): Texts {
  return languages[pickLanguage(locale)];
}

/** Texts in the Windows display language. Also marks the page with that language. */
export function loadTexts(): Texts {
  document.documentElement.lang = pickLanguage(navigator.language);
  return textsFor(navigator.language);
}
