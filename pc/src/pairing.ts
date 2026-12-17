import { invoke } from "@tauri-apps/api/core";

const q = document.getElementById("q")!;
invoke<string | null>("pairing_info").then((name) => {
  if (name) q.textContent = `„${name}" möchte seinen Bildschirm teilen. Zulassen?`;
});
document.getElementById("yes")!.addEventListener("click", () => invoke("pairing_answer", { allow: true }));
document.getElementById("no")!.addEventListener("click", () => invoke("pairing_answer", { allow: false }));
