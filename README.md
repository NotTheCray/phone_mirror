# Phone Mirror

Spiegelt Bildschirm und Ton deines Android-Handys per WLAN in ein kleines Fenster auf deinem Windows-PC.

- `android/` – Handy-App (Kotlin). Start per Schnelleinstellungs-Kachel.
- `pc/` – PC-Programm (Tauri). Läuft im Hintergrund im Infobereich der Taskleiste.
- `protocol/` – Netzwerkprotokoll zwischen beiden.
- `docs/` – Design und Bauplan.

## Bauen

Voraussetzungen: Rust, Node 20+, Android SDK, ein JDK 17+ (`JAVA_HOME`).

- PC: `cd pc && npm install && npm run tauri build`
- Handy: `cd android && ./gradlew installDebug` (beim ersten Mal per USB-Debugging)
