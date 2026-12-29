<div align="center">

<img src="design/logo/logo-rounded.png" alt="Phone Mirror logo" width="128" />

# Phone Mirror

**Your Android screen and sound in a small window on your Windows PC. Over Wi-Fi, no cable.**

</div>

Tap a tile on your phone and the window opens on your PC. No account, no cloud, no ads. The stream goes straight from your phone to your PC.

<div align="center">

<img src="docs/phone-app.png" alt="The phone app twice: the normal version with start button, sound and quality, and the version with private apps" width="620" />

*The phone app: the normal version and the one with private apps*

</div>

## Features

- **Picture and sound** over your local network, H.264 video and uncompressed audio
- **Finds your PC by itself**, no typing of IP addresses
- **Private apps** (experimental, separate version): pick apps that should not show up on the PC. While one is open, the phone sends neither picture nor sound.
- **Screenshots and recordings** right from the window
- **Always on top**, and four quality presets from sharp to data saving
- **Light on your PC**: the app waits in the tray and only opens a window while you mirror

You control the phone on the phone. Phone Mirror shows it, it does not remote control it.

## Security

**Only use Phone Mirror in a network you trust, like your home Wi-Fi.**

- The stream is **not encrypted**. Someone in the same network could record it.
- The PC asks before it accepts a new phone. The phone does **not** verify that the PC is really yours.

Do not use it in a café, hotel or school network. Encrypted pairing is the most important open task, and help is welcome.

## Requirements

- Windows 11 (64-bit). Windows 10 may work but is untested.
- Android 10 or newer
- Both devices in the same network

There is no iPhone version.

## Download

Get the files for your PC and your phone from the [latest release](https://github.com/NotTheCray/phone_mirror/releases/latest):

- **Windows:** `PhoneMirror-<version>-windows-x64-setup.exe`. The installer is not signed, so Windows SmartScreen warns you. Click *More info*, then *Run anyway*.
- **Android:** `PhoneMirror-<version>-android.apk`. Open it on your phone. Android asks you to allow installs from your browser or file manager.

You only need the third file if you want [private apps](#private-apps-experimental).

`SHA256SUMS.txt` lets you check that a download is intact. You would rather not trust ready-made files? Build it yourself.

## Build it yourself

You need [Rust](https://rustup.rs), Node.js 20.19 or newer, the Android SDK and JDK 17 or newer (`JAVA_HOME`).

**PC**

```bash
cd pc
npm install
npm run tauri build
```

The installer is in `pc/src-tauri/target/release/bundle/nsis/`.

**Phone** (turn on USB debugging and connect the phone once)

```bash
cd android
./gradlew installStandardDebug   # or installPrivacyDebug for the version with private apps
```

## First start

1. Start Phone Mirror on the PC. When the Windows firewall asks, allow **private networks**. Otherwise your phone cannot find the PC.
2. Open the app on the phone and allow notifications and audio recording.
3. Edit your quick settings and add the **Phone Mirror** tile.

From then on: tap the tile and confirm. The first time, the PC asks whether it may accept the phone.

The app follows the language of your phone and PC. It speaks English and German. [CONTRIBUTING.md](CONTRIBUTING.md#translations) shows how to add another language.

## Private apps (experimental)

There is a second Android version that blacks out apps of your choice on the PC, for example your mail. This is still experimental: do not rely on it for anything that must stay secret.

To notice which app is open, it needs an accessibility service. It only reads the names of open apps and sends them nowhere. Fraud apps like to abuse accessibility services, so Google Play Protect usually blocks this version when you install it on the phone itself. Install it from your PC instead:

1. Turn on USB debugging on the phone and connect it with a cable.
2. Get [adb](https://developer.android.com/tools/releases/platform-tools) and run:

   ```bash
   adb install -r PhoneMirror-<version>-android-private-apps.apk
   ```

3. Open the app, choose your private apps and turn on the accessibility service it asks for.

It replaces the normal version, and you can switch back at any time by installing the normal APK.

## Good to know

- Apps with copy protection, such as banking apps or Netflix, stay black. Android does not allow anything else.
- Some apps do not allow audio capture and stay silent.
- Calls, the ringtone and most notification sounds are never sent.

## How it is built

| Folder | Content |
|---|---|
| `android/` | Phone app (Kotlin) |
| `pc/` | PC app (Tauri: Rust and TypeScript) |
| `protocol/` | [Network protocol](protocol/PROTOCOL.md) between the two |

Run the tests:

```bash
cd pc && npm test
cd pc/src-tauri && cargo test
cd android && ./gradlew test
```

## Contributing

Bug reports, ideas and pull requests are welcome. [CONTRIBUTING.md](CONTRIBUTING.md) explains how it works.

## License

[GPL-3.0](LICENSE). You may use, change and share Phone Mirror. If you pass on a changed version, it has to stay open source too.

The icons in the app are from [Tabler Icons](https://tabler.io/icons) ([MIT](licenses/tabler-icons.txt)).
