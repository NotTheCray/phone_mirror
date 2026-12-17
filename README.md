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

## Benutzung

**PC (einmalig):** `pc/src-tauri/target/release/bundle/nsis/Phone Mirror_0.1.0_x64-setup.exe` installieren und starten.
Beim ersten Start fragt die Windows-Firewall: **„Private Netzwerke" zulassen**, sonst findet das Handy den PC nicht.
Im Tray-Menü (Symbol unten rechts) kannst du „Mit Windows starten" anhaken.

**Handy (einmalig):** USB-Debugging an, Handy per Kabel anschließen, dann `cd android` und `./gradlew installDebug`.
App „Phone Mirror" öffnen und Benachrichtigungen + Audioaufnahme erlauben.
Schnelleinstellungen aufklappen → Stift/Bearbeiten → Kachel **„Phone Mirror"** hinzufügen.

**Täglich:** Kachel antippen → „Starten" bestätigen (ggf. „Eine App teilen" wählen) → auf dem PC geht das Fenster auf.
Beim allerersten Mal fragt der PC „Zulassen?".

**Im Fenster:** Maus bewegen zeigt die Leiste: 📌 immer im Vordergrund, 📷 Screenshot (`Bilder\PhoneMirror`),
⏺ Aufnahme (`Videos\PhoneMirror`), Qualität, Ton (nur PC / PC + Handy).

**Bekannte Grenzen:** Apps mit Kopierschutz (Banking, Netflix) erscheinen schwarz. Manche Apps lassen sich nicht
mitschneiden (stumm). Anrufe, Klingelton und die meisten Benachrichtigungstöne werden nie übertragen.

**Test ohne Handy:** Während das PC-Programm läuft: `node pc/tools/fakephone.mjs 30000` spielt 30 s lang einen Piepton
über ein Fake-Handy ins Fenster (das Fake-Handy muss dafür in `%APPDATA%\PhoneMirror\trusted.json` stehen).

## Getestet

- PC-Leerlauf: ~2–4 MB eigener Speicher, kein WebView-Prozess. Nach einer Sitzung: Fenster und WebView weg, ~2 MB.
- Fake-Handy-Sitzung: Verbinden, Fenster geht auf, Stopp schließt es.
- PC wird per mDNS im Netzwerk gefunden.
- Noch offen (braucht dein Handy): echtes Bild, Ton, Latenz, Drehen, Discord-Test, „Ton nur am PC".
