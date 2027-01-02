<h1 align="center">
  <img src="docs/readme/neardrop.svg" width="100%" alt="NearDrop — Local sharing for Android and Windows">
</h1>

<p align="center">
  <strong>Send files, folders and clipboard content over Wi-Fi or a hotspot.</strong><br>
  No account, cloud storage or internet connection required for transfers.
</p>

<p align="center">
  <a href="https://github.com/akhilbehara999/neardrop/releases/tag/v0.6.2"><img alt="Version 0.6.2" src="https://img.shields.io/badge/version-0.6.2-ff7949?style=flat-square"></a>
  <a href="https://github.com/akhilbehara999/neardrop/actions/workflows/verify.yml"><img alt="NearDrop build and test status" src="https://github.com/akhilbehara999/neardrop/actions/workflows/verify.yml/badge.svg?branch=main"></a>
</p>

## NearDrop 0.6.3 · local build

Use the matching 0.6.3 APK and Windows build for the new QR flow. The public downloads below are for the previous release.

### Published downloads · 0.6.2

Install the same version on both devices. For most phones, choose the **universal APK**.

| Platform | Download | Installation |
| :--- | :--- | :--- |
| Android 9+ | **[Universal APK ↓](https://github.com/akhilbehara999/neardrop/releases/download/v0.6.2/NearDrop-0.6.2-universal.apk)** · 3.5 MiB | Install NearDrop on your phone. |
| Windows x64 | **[Setup EXE ↓](https://github.com/akhilbehara999/neardrop/releases/download/v0.6.2/NearDrop-0.6.2-Windows-x64-Setup.exe)** | Includes Java and **Send with NearDrop** in File Explorer. |
| Windows x64 | **[Portable ZIP ↓](https://github.com/akhilbehara999/neardrop/releases/download/v0.6.2/NearDrop-0.6.2-Windows-x64.zip)** | Extract the whole folder and open `NearDrop.cmd`. |

[Release notes and all files](https://github.com/akhilbehara999/neardrop/releases/tag/v0.6.2) · [SHA-256 checksums](https://github.com/akhilbehara999/neardrop/releases/download/v0.6.2/SHA256SUMS.txt) · [Source ZIP](https://github.com/akhilbehara999/neardrop/releases/download/v0.6.2/NearDrop-0.6.2-source.zip)

> [!IMPORTANT]
> **Pre-release build.** Windows Setup is unsigned. Keep Windows security protections enabled. The Android APK has its own signing certificate and app storage. If you use the original Android app, export any private files you want to keep before uninstalling it.

<details>
<summary>Android downloads by processor</summary>

- [ARM64](https://github.com/akhilbehara999/neardrop/releases/download/v0.6.2/NearDrop-0.6.2-arm64-v8a.apk) for 64-bit ARM phones and tablets
- [ARMv7](https://github.com/akhilbehara999/neardrop/releases/download/v0.6.2/NearDrop-0.6.2-armeabi-v7a.apk) for 32-bit ARM devices
- [x86_64](https://github.com/akhilbehara999/neardrop/releases/download/v0.6.2/NearDrop-0.6.2-x86_64.apk) for compatible Intel or AMD devices and emulators

</details>

## Send a file

1. Connect both devices to the same Wi-Fi or hotspot.
2. Choose **Send → Browse files**. After you select files, a fresh QR and six-digit code appear. Keep the QR private.
3. On the other device, open **Receive**. On Android, scan the QR for immediate pairing. On Windows, type the six digits and compare the confirmation digits with the sender. Enable discovery on the sender for code entry.
4. On Windows the **Send** button turns green when paired. Press it to send. On Android, use **Send** after a scan or **Connect & send** when confirming a typed code.
5. Review the files on the receiving device. After delivery, the file connection closes. Select your next batch for a new code.

On Windows, drop files onto Send or choose **Send with NearDrop** in Explorer. On Android you can also use the system Share menu. Find your transfers under **Settings → Transfers** on Windows or **Transfers** on Android.

## Inside NearDrop

![Windows file pairing](docs/screenshots/desktop-pair.png)

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/desktop-home-dark.png">
  <img src="docs/screenshots/desktop-home.png" width="100%" alt="Windows home with three round actions for Send, Receive and Settings">
</picture>

<p align="center">
  <img src="docs/screenshots/android-send.png" width="31%" alt="Browse files or sync clipboard">
  <img src="docs/screenshots/android-invite.png" width="31%" alt="Sample QR and six-digit code for file sharing">
  <img src="docs/screenshots/android-receive.png" width="31%" alt="Enter a code or scan a QR">
</p>

The Windows file panels below show 0.6.3. Other examples show 0.6.2. Example QR images are for illustration only.

<details>
<summary>More screens</summary>

| Windows Send | Windows Receive |
| :---: | :---: |
| ![Send](docs/screenshots/desktop-send.png) | ![Receive](docs/screenshots/desktop-receive.png) |

[Windows settings](docs/screenshots/desktop-settings.png) · [Android settings](docs/screenshots/android-settings.png) · [Android home](docs/screenshots/android-light-home.png)

</details>

## What changed in 0.6.3

- File transfers use one-time pairing. Windows shows a QR beside the queue, a connection-aware Send button and inline progress. Receive uses six digits.
- Clipboard sync has its own QR and stays connected independently of file transfers.

### Earlier changes in 0.6.2

- Windows opens with three round buttons on a soft gradient. Buttons respond to hover and press, and page transitions follow the Windows animation preference. Press **Esc** to return home.
- Both apps have three settings switches for dark mode, discovery and synced text history.
- Large batches can use parallel transfers automatically. File offers omit previews. Updates are checked manually.
- The Android launcher now displays **NearDrop**. The package identity and signing certificate remain compatible with the previous preview.

## Link your clipboards

1. On Windows, select **Send → Sync clipboard** to display a QR.
2. On Android, tap **Send → Sync clipboard** and point the phone at the Windows QR.
3. Scanning the clipboard QR enables two-way sync immediately. Only scan a trusted PC. Copy new text or an image to share it.

Back keeps the link. Android pauses clipboard access when NearDrop loses focus or the phone locks. Returning can sync the latest copy. Selecting text or a photo alone does not share it. Use **Share → NearDrop → Copy and sync** for supported content.

Sync stays active until stopped or disconnected. Disconnect before copying passwords or codes because sensitive-content filters can miss them.

<details>
<summary>Clipboard limits and history</summary>

Text and links can be up to 64 KiB. NearDrop preserves basic formatting and scales images to fit 1024 pixels, with a 2 MiB PNG limit. Sync never types or pastes into another app.

Enable **Keep synced text** in Settings. Disconnect sync to review saved items on Android Home or in Windows Settings. Turning the option off clears all entries, including pins.

</details>

## Troubleshooting

<details>
<summary>My other device doesn't appear</summary>

Keep Send and Receive open on the same local network. Check **Discoverable** on Windows or **Visible to nearby devices** in Settings. If discovery is blocked, try the sender QR. Guest Wi-Fi can prevent devices from communicating even when both have internet access. Try a personal hotspot or open the network check in Settings. Allow Windows firewall access only on a trusted private network.

</details>

<details>
<summary>A transfer stopped or the receiver ran out of space</summary>

Free space on the receiver and retry with the same source files and destination. NearDrop checks saved chunks before resuming. After a restart or receiver address change, pair again and approve the batch. Incomplete transfer records are retained for up to seven days.

</details>

<details>
<summary>How many files can I send? What happens to duplicates?</summary>

Each batch supports up to 100 files. Folders keep their relative paths, and empty directories are omitted. Parallel mode can transfer several large files at once. When a different file has the same name, the receiver chooses **Rename**, **Skip** or **Replace**.

</details>

## Privacy and verification

NearDrop uses direct TLS connections and verifies chunks and completed files with SHA-256. The receiver approves each batch, including transfers from remembered devices. Keep pairing codes and QR images private.

The 0.6.0 test run verified **10,000 files in 100 batches** and a **1 GiB transfer** over local loopback. Physical Wi-Fi performance, device compatibility and independent security review remain open.

[Privacy guide](PRIVACY.md) · [0.6.2 verification and device checklist](docs/qa/release-0.6.2.md) · [Report an issue](https://github.com/akhilbehara999/neardrop/issues/new)

## For developers

The shared Java core handles discovery, pairing, transfer approval and recovery. [Blood](blood/) plans chunk sizes and validates resume offsets. Windows runs the compiled WebAssembly module through Chicory. Android ships native libraries for three architectures.

[Build and test guide](docs/development.md) · [Verification workflow](.github/workflows/verify.yml) · [Windows installer](desktop/installer/README.md) · [Third-party notices](licenses/)
