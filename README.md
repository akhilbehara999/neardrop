# NearDrop 0.6.0 preview

NearDrop shares files and clipboard content between nearby Windows and Android devices over Wi-Fi or a hotspot.

Use **0.6.0 on both devices** for six-digit pairing. Install the same preview on both devices to use clipboard sync and incoming previews.

- **Send** opens a QR invitation. On the other device, open **Receive** and scan it on Android or import the QR image on Windows. Alternatively, select a sender on the radar and enter the six digits shown on Send.
- **Choose a device** by holding a file in the outgoing queue. The picker shows nearby devices running Receive. The whole selection is sent after pairing and confirmation. A long press on an Android received file prepares a new transfer.
- **Clipboard** offers one-time text exchange or optional two-way sync. From Send choose Clipboard, start sync and approve it on the receiver. Only new changes are synchronized. Keep NearDrop open on Android. Leaving the activity or changing its page ends sync. Stop sync manually on either device or let it expire after five idle minutes.
- **File browser** lets you select several items, see their total size and filter by category. Android lists private received files and uses the system picker for other sources. Windows displays thumbnails for supported photos. You can also drag queued files onto nearby receivers.
- **System controls** include the Windows notification area menu, the installed Explorer shortcut, Android Share and a Receive tile you can add in Quick Settings. Windows requests the system backdrop where available. System appearance is read on launch unless overridden.
- **Privacy** in Settings controls visibility and sender previews. Turning discovery off hides your device from automatic lists. Use the sender QR to pair. Discovery advertises a device label with battery level where available. Previews are off by default. If enabled, the other device sees up to 12 small photo thumbnails or text excerpts of up to 512 bytes before accepting. Treat previews as unverified hints.
- **Confirm** — Compare the confirmation digits on both screens before approving. You only type the first code. If discovery is blocked, scan or import the QR instead. Keep codes and QR images private.

### Changes in 0.6.0

- Discovery refreshes sender invitations on network changes while the pairing view is active. Select a saved receiver to reconnect. Re-pair after a receiver address changes.
- Storage preflight covers the batch and checkpoint checks reserve 8 MiB of free space. Completed receipt metadata rotates when capacity is reached. Interrupted data is preserved. Each batch still accepts at most 100 files.
- Enable **Keep synced text** in Settings to keep 12 encrypted in-memory items. View, pin, copy or clear them on Android Home or Windows Settings. Stop sync first. Pins expire with the session history.
- Use Ctrl+1 through Ctrl+5 for desktop navigation. Hindi and Telugu translations cover primary navigation only. Network diagnostics can export a summary without addresses or file paths.
- Optional startup checks contact GitHub for stable releases once a day at most. Installation remains manual.

Read the [privacy information](PRIVACY.md), [test results](docs/qa/results-0.6.0.md) and [release checklist](docs/qa/release-0.6.0.md) before distributing builds.

[Previous release • 0.4.1 and SHA-256 checksums](https://github.com/akhilbehara999/neardrop/releases/tag/v0.4.1-preview.1)

- **Windows x64** — Use the unsigned Setup EXE or extract the portable ZIP and open NearDrop.cmd. Both include Java. The sidebar adapts to narrower windows and keeps labels visible.
- **Android 9+** — Choose the universal APK if you are unsure of your processor. NearDrop Preview installs alongside 0.4.0 with a separate signing certificate, app data and transfer history. Keep the original app installed to retain access to its private files.
- **Manual testing** — Try resizing the desktop window while pairing, switching tabs, and resuming a paused transfer. Physical-device testing is pending.

To build the separate Android preview, set `NEARDROP_PREVIEW=1` with a dedicated signing key when running `android/build.sh`. Set the same flag and `NEARDROP_EXPECTED_CERT_SHA256` to the preview certificate digest when running `android/verify-release.sh`. The default build retains the original application ID.

### Clipboard limits

Sync supports plain text and links up to 64 KiB, basic HTML emphasis and images converted to PNG up to 2 MiB, scaled down to fit 1024 pixels. Sync replaces clipboard contents. It never types or pastes into an app. Android sensitive flags and common password or verification-code patterns are filtered during live sync. Detection is imperfect. Stop sync before copying anything private. One-time sharing remains available with explicit confirmation. Clipboard image files on Android are private, and the app removes old cached images on startup.

## Previous release • 0.4.0

NearDrop is an experimental offline-first file sharing utility for Android and Windows. The v0.4.0 preview includes the refreshed interface and expanded transfer features. This is a production candidate, not a certified stable release. The six pinned Maven dependencies returned no listed advisories in the 2027-01-01 OSV scan after upgrading Bouncy Castle to 1.87; see [security scan](docs/qa/security-scan.md). Physical Android/Windows device and hotspot testing remain pending.

### Download v0.4.0 (preview)

| Platform | Package |
| --- | --- |
| Android 9+ (ARM64, most modern phones) | [ARM64 APK](https://github.com/akhilbehara999/neardrop/releases/download/v0.4.0/NearDrop-0.4.0-arm64-v8a.apk) |
| Android 9+ (32-bit ARM) | [ARMv7 APK](https://github.com/akhilbehara999/neardrop/releases/download/v0.4.0/NearDrop-0.4.0-armeabi-v7a.apk) |
| Android 9+ (x86_64) | [x86_64 APK](https://github.com/akhilbehara999/neardrop/releases/download/v0.4.0/NearDrop-0.4.0-x86_64.apk) |
| Android 9+ (all three architectures) | [Universal APK](https://github.com/akhilbehara999/neardrop/releases/download/v0.4.0/NearDrop-0.4.0-universal.apk) |
| Windows x64 installer | [Setup EXE](https://github.com/akhilbehara999/neardrop/releases/download/v0.4.0/NearDrop-0.4.0-Windows-x64-Setup.exe) |
| Windows x64 portable | [ZIP with bundled Java](https://github.com/akhilbehara999/neardrop/releases/download/v0.4.0/NearDrop-0.4.0-Windows-x64.zip) |

[Release notes and checksums](https://github.com/akhilbehara999/neardrop/releases/tag/v0.4.0)

## 0.6.0 interface

**Windows actual app-code render (light)**

![Windows send screen](docs/screenshots/desktop-send.png)

**Windows actual app-code render (dark)**

![Windows dark appearance](docs/screenshots/desktop-send-dark.png)

**Earlier Android concept (not a physical-device screenshot)**

![Android interface concept](docs/design/android.jpg)

## New in v0.4

- Transfer folders with relative paths, duplicate rename/skip/replace, and independently approved sharing to up to eight receivers. The folder manifest supports up to 100 files; empty directories are omitted. v0.4 senders need a v0.4 receiver, while the new receiver accepts legacy flat transfers.
- Adaptive transport buffer and parallel transfer waves based on measured throughput and available memory. Blood's fixed durable chunk boundaries remain unchanged for resume integrity.
- Trusted nearby receiver identities, with explicit receiver approval still required on every session; no shared credentials or unattended transfer.
- Explicit plain-text share/copy, safe bounded file previews and local connection/storage diagnostics. No command execution, automatic paste or silent clipboard access.
- Manual and optional daily startup GitHub update checks and SHA-256 verification. No automatic installation, telemetry or internet requirement for file sharing.
- Windows installer and Explorer context-menu integration; existing Android Share integration remains. The direct-download Windows executable is unsigned and may show a Windows reputation warning. Keep security protections enabled and verify the release checksums.



## Existing core functionality

- Porcelain & Orange visual identity, simple Send and Receive actions, light/dark appearance.
- Nearby discovery on the same IPv4 subnet; verify the displayed code, compare the confirmation digits and approve the pairing. QR remains available if broadcasts are blocked.
- Guided Wi-Fi and hotspot connection using system settings, without requiring an Internet service.
- Resume interrupted files across receiver restarts: verified chunks and manifests are stored privately for seven days. The sender saves a queue and asks for a fresh pairing and receiver approval. Restarting does not automatically send a file.
- Exact batch manifest approval, and optional adaptive parallel transfers of 2–3 large files. Adaptive parallel transfer is enabled for new installs. Saved preferences are preserved. Within a live approved batch, transient socket interruptions can retry up to three times with the same grant. If the receiver restarts or changes address, pair again and resume the queue. No claim of improved real Wi-Fi speed without physical benchmarks.
- Android local transfer notification and foreground service for background/screen-lock use. Force close/task removal pauses the session and requires fresh pairing on reopen. Android 13+ notification permissions and device battery behavior apply.
- Persistent local transfer history and Android Share menu support; received files can be exported or explicitly opened/shared.
- ARM64, ARMv7, x86_64 and universal Android 9+ builds; Windows x64 portable package.

## Getting started

1. Connect both devices to the same Wi-Fi, or turn on a phone hotspot in system settings and connect the other device to it. This does not require Internet access, although certain devices may require mobile data to enable a hotspot.
2. On the receiver open Receive and choose the local network and destination. Start receiving. The receiver may be discoverable nearby while this session is active.
3. Open Send and select files. Scan the sender QR from Receive or enter the sender code. Compare the confirmation digits before accepting.
4. Receiver sees an exact file manifest and explicitly approves it. Watch progress and data rate while the send is active. You can pause and later continue, including after restart with the same source files and a new secure pairing; receiver must retain its state and reapprove.
5. Android stores received files privately until you open/share/export them. Windows saves to the selected folder. Different existing files are never overwritten without the receiver's explicit Replace choice; Rename or Skip are also available.

Windows: run the setup executable or extract the portable package and open the launcher; the Java runtime is bundled. Allow incoming connections for private trusted networks only if Windows firewall asks. Android: install the right architecture or the universal APK; original package/signing certificate retained. Do not disable security protections.

## Transport and security

Receivers batch disk syncs every 8 MiB and flush remaining verified chunks when paused, disconnected or finished. After an abrupt power loss, some recent chunks may need retransmission. The resume journal is rechecked before reuse.

Blood 0.0.28 plans bounded 256 KiB, 1 MiB and 4 MiB chunks and validates offsets. ARM64 uses the original native Blood library; ARMv7 and x86_64 use the exact Blood-compiled WASM mechanically translated through WABT 1.0.42 to native C, tested against the same Wasm outputs. Desktop uses the Blood WASM through Chicory.

Java implements encrypted direct TLS 1.2/1.3, temporary QR-pinned sender certificates, a pinned nearby certificate authenticated during six-digit pairing by Bouncy Castle J-PAKE, a 256-bit transfer token, receiver consent, SHA-256 chunk and final content validation, safe filenames, atomic resume journal, and explicit duplicate destination handling. Discovery broadcasts only untrusted metadata on private selected IPv4 subnets; no transfer credential in UDP. IP/Wi-Fi firewall and broadcast filtering can affect discovery; QR remains available. Receiver discovery uses UDP 44837 and sender discovery uses UDP 44839. Each invitation has its own six-digit PIN. It is never broadcast. A peer without a selected device tries up to six local candidates. Five failed PIN exchanges temporarily block new PIN attempts until the receiver’s one-minute rate limit window resets. QR uses the same rate limits.

The desktop build downloads FlatLaf 3.6.2 from Maven Central and verifies it against `desktop/flatlaf.sha256`.

No cloud accounts, ads, external transfer server or telemetry. Optional manual and startup update checks connect to GitHub. This experimental preview has not had an independent security audit. Use trusted local networks and verify device codes. No production-security guarantee.

## Build and tests

Use JDK 21, Android SDK 35/build tools 35 and NDK r27d; WABT 1.0.42 for alternate ABIs. `android/restore-toolchains.sh` restores pinned official tools. Obtain the exact dependencies via `fetch-deps.sh` and validate against `deps-sha256.txt`. `android/build.sh` builds each Android ABI plus universal. The private signing key is deliberately excluded. `desktop/build-desktop.sh` builds the Windows JAR and portable package. The original Blood ARM64 and WASM artifacts and generated compatibility sources are included.

Tests live in `tests/`. Host loopback tests cover Blood chunk boundaries, TLS auth and pinning, explicit approvals, persisted resume across restart, corrupted journal recovery, idempotency, collision-safe saves, exact batch grant enforcement, local UDP discovery with approval, and actual SHA-verified transfers. No physical-device/hotspot performance claims. 

## Production acceptance

See [device test checklist](docs/qa/production-device-checklist.md). A build is not declared production-ready until the actual device matrix and security review pass.
