# Phone Mirror wire protocol, version 1

One TCP connection per session, phone → PC on port **27183**. PC is found via mDNS service
`_phonemirror._tcp.local.` (TXT: `id=<pc uuid>`, `name=<hostname>`). `TCP_NODELAY` on both sides.

## Framing

Every message = 14-byte header + payload. All integers big-endian.

| offset | size | field |
|---|---|---|
| 0 | 1 | `type` (u8) |
| 1 | 1 | `flags` (u8) |
| 2 | 8 | `pts_us` (i64), microseconds, phone monotonic clock (`System.nanoTime()/1000`) |
| 10 | 4 | `len` (u32), payload length, max 8 MiB (8 388 608). Larger → protocol error, close. |

## Message types

| type | name | direction | payload |
|---|---|---|---|
| 0x01 | HELLO | phone→PC | JSON `{"v":1,"deviceId":"<uuid>","deviceName":"<string>"}` |
| 0x02 | HELLO_ACK | PC→phone | JSON `{"accepted":bool,"reason":null\|"busy"\|"denied"\|"version"}` |
| 0x10 | VIDEO_FORMAT | phone→PC | JSON `{"width":u32,"height":u32}`; always followed by VIDEO_CONFIG and a keyframe |
| 0x11 | VIDEO_CONFIG | phone→PC | H.264 Annex-B SPS+PPS |
| 0x12 | VIDEO_FRAME | phone→PC | H.264 Annex-B access unit; `flags & 0x01` = keyframe |
| 0x20 | AUDIO_FORMAT | phone→PC | JSON `{"sampleRate":48000,"channels":2,"encoding":"s16le"}` |
| 0x21 | AUDIO_FRAME | phone→PC | interleaved s16le PCM, 10 ms (480 frames × 2 ch = 1920 bytes) |
| 0x30 | CONTROL | both | JSON `{"cmd":"stop"\|"requestKeyframe"\|"setQuality"\|"setAudioMode"\|"visibility"\|"privacy"\|"ping", "preset"?: "sharp"\|"smooth"\|"fast"\|"saver", "mode"?: "pc_only"\|"both", "visible"?: bool, "on"?: bool}` |

## Session rules (PC side)

1. First frame must be HELLO within 3 s.
2. `v != 1` → HELLO_ACK `version`, close.
3. A session is already active → HELLO_ACK `busy`, close; the active session is untouched.
4. Unknown `deviceId` → user is asked "allow this phone?"; no → `denied`; yes → remembered.
5. No frame for 5 s → session ends (timeout).
6. CONTROL `stop` or EOF → session ends.
7. While a session runs the PC sends CONTROL `{"cmd":"ping"}` every second. The phone treats 5 s
   without any data from the PC as a lost connection (half-open TCP). Unknown CONTROL commands are ignored.
8. Private apps: phone → PC `{"cmd":"privacy","on":true}` while an app from the user's private list
   is visible. The phone sends no VIDEO_FRAME/AUDIO_FRAME meanwhile (format/config still flow);
   after `on:false` the next video frame is a keyframe. The PC paints "Private App" over the picture.

JSON payloads are UTF-8, compact (no spaces), keys in the order shown. Optional fields that are absent are omitted.

## Notes

(Device findings, e.g. audio-mode behaviour, are recorded here.)

- **Audio mode `pc_only`** is implemented by setting STREAM_MUSIC volume to 0 during the session and
  restoring it afterwards. Assumption: playback capture is taken before the stream volume is applied.
  **Not yet verified on the owner's Samsung (Android 17)** — check in the first device test. If the PC
  goes silent too, the fallback is a UI hint (see plan Task 8).
