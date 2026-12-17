import { defineConfig } from "vite";

export default defineConfig({
  clearScreen: false,
  server: { port: 1420, strictPort: true, watch: { ignored: ["**/src-tauri/**"] } },
  build: {
    target: "es2022",
    rollupOptions: { input: { mirror: "mirror.html", pairing: "pairing.html" } },
  },
  test: { environment: "node" },
});
