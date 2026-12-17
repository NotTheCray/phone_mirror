// Temporary Task 1 test content: moving bar + 440 Hz tone (removed at end of Task 1).
const canvas = document.getElementById("screen") as HTMLCanvasElement;
const ctx = canvas.getContext("2d")!;
canvas.width = 540; canvas.height = 1200;
let y = 0;
function tick() {
  ctx.fillStyle = "#111"; ctx.fillRect(0, 0, canvas.width, canvas.height);
  ctx.fillStyle = "#3af"; ctx.fillRect(0, y, canvas.width, 60);
  y = (y + 8) % canvas.height;
  requestAnimationFrame(tick);
}
tick();
const ac = new AudioContext({ latencyHint: "interactive", sampleRate: 48000 });
const osc = ac.createOscillator(); osc.frequency.value = 440;
const g = ac.createGain(); g.gain.value = 0.15;
osc.connect(g).connect(ac.destination); osc.start();
document.addEventListener("click", () => ac.resume());
