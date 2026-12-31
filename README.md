# NearDrop

**Share files directly. No account. No internet needed.**

NearDrop is an experimental offline-first file-transfer tool for Android and Windows. It pairs devices through QR codes and sends files across the same Wi-Fi network or an existing hotspot, using encrypted local transfers and a chunk planner written in **Blood**.

## Downloads

| Platform | Package |
| --- | --- |
| Android 9+ (ARM64) | [Download APK](https://github.com/akhilbehara999/neardrop/releases/download/v0.2.0/NearDrop-0.2.0.apk) |
| Windows 10/11 x64 | [Download portable ZIP](https://github.com/akhilbehara999/neardrop/releases/download/v0.2.0/NearDrop-0.2.0-Windows-x64.zip) |

Windows: extract the archive and double-click `NearDrop.cmd`. Java is bundled. Android: install the APK; v0.2.0 upgrades v0.1 with the same package and signing certificate.

## Interface

**Windows (actual app-code render)**

![Windows Send screen](docs/screenshots/windows-send.png)

**Android (approved design concept; physical-device screenshot pending)**

![Android UI design](docs/screenshots/android-approved-concept.jpg)

## Highlights

- Android ↔ Android, Android ↔ Windows and Windows ↔ Windows on a shared local network.
- QR and copy/paste pairing; explicit consent for incoming files.
- Multi-file selection, real transfer speed and progress, adaptive chunk sizing, resume within an active receiver session.
- Direct TLS, certificate pinning, file integrity validation and collision-safe filenames.
- No cloud service, login, telemetry or Internet dependency.

## UI refresh
The Android and Windows interfaces share a light ivory, midnight ink and teal design, interlocking-arrow brand mark, and clear Send/Receive flows. Android adds Home, Transfers and Settings, real batch progress, and pause/resume controls. Windows adds the sidebar, drag-and-drop, QR image import, pairing controls and transfer receipts. The existing Blood chunk planner and shared Java transfer protocol are unchanged and compatible with v0.1.

## Use
1. Connect both devices to the same local network; if no router, enable a phone hotspot using system settings (mobile data need not be on if the device allows local hotspot connections). Join it from the other device. On Windows allow the app/Java through the private-network firewall if prompted; never disable the firewall.
2. On receiver select Receive, choose the network address and receive destination. The QR contains the private IPv4 endpoint, temporary random pairing token and certificate fingerprint. Treat the pairing code like a temporary secret.
3. On sender scan QR (Android; desktop QR import/manual code) or paste copied code, choose files and send. Receiver must explicitly accept each new file.
4. Pause sending and retry the identical file while receiver session remains open; verified contiguous chunks resume. Ending the receive session or letting pairing expire discards incomplete files. Received files are revealed only after complete SHA-256 verification. Duplicate destination filenames never overwrite existing ones.
5. Android receives to app-managed storage and offers explicit user export/share. On Windows choose a normal folder.

## Architecture
Blood 0.0.28 implements adaptive chunk sizing (256 KiB, 1 MiB or 4 MiB), count, bounds and resume offset checks; same code compiled into WebAssembly for desktop (Chicory 1.6.1) and ARM64 native library via JNI for Android.
Java shared transport implements direct TLS 1.2/1.3 JSSE, temporary QR-pinned self-signed receiver certificate, random 256-bit session token, explicit file consent, SHA-256 per-chunk and final-file integrity, bounded streaming, no overwrite and session-scoped resume. Bouncy Castle 1.81 certificate construction. No custom cryptography.
Private IPv4 addresses only; no Internet servers/discovery/telemetry. Android INTERNET permission required for local sockets; camera permission only for QR scan. Sender batches sequential files with adaptive chunks on one TCP stream per file; no claimed speedup from multiple sockets.
User-managed hotspot association in system settings, no automatic hotspot controller. Desktop UI Java Swing, portable Windows x64 JRE. Android native Java and system file picker.

## Validation and caveats
Host end-to-end using exact Blood Wasm + Java transport: QR round-trip, bad token/wrong certificate rejected before user consent, denied transfer, pause after 2 MiB then resume from exact verified offset, byte equality, duplicate retry idempotency, collision-safe filename, zero-byte file, path traversal and public-IP rejection. Actual phone-to-phone/phone-to-PC LAN/hotspot speed and QR camera require physical-device testing. Blood pre-alpha; experimental test version, not production security audited.

## Build
JDK 21, Android platform 35, build tools35, NDK r27d, Blood 0.0.28. Maven dependencies: ZXing core 3.5.3, bcprov/bcpkix/bcutil-jdk18on 1.81, Chicory runtime/wasm 1.6.1. Prototype signing keys excluded from source.

80 MiB loopback TLS regression: 4 MiB Blood-planned chunks, SHA match, wall 1.91s including hash prep and verification (~42.0 MiB/s). This is local cloud computer throughput, not a Wi-Fi or phone test.

v0.2 release QA: all shared Blood/planner/TLS tests passed; Android compilation, signing certificate continuity, APK alignment and ARM64 native-library identity verified; desktop packaged JAR self-test verified QR round-trip, invalid pairing, multi-file and duplicate handling, navigation at 960x650, and progress at 50/100%. No physical device/emulator Android runtime or physical Windows launch test. Desktop preview images came from headless app rendering.
