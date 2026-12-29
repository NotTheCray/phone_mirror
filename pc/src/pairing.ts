import { invoke } from "@tauri-apps/api/core";
import { loadTexts } from "./i18n";

const t = loadTexts();
const yes = document.getElementById("yes")!;
const no = document.getElementById("no")!;
yes.textContent = t.allow;
no.textContent = t.deny;

const q = document.getElementById("q")!;
q.textContent = t.pairUnknown;
invoke<string | null>("pairing_info").then((name) => {
  if (name) q.textContent = t.pairNamed.replace("{name}", () => name);
});
yes.addEventListener("click", () => invoke("pairing_answer", { allow: true }));
no.addEventListener("click", () => invoke("pairing_answer", { allow: false }));
