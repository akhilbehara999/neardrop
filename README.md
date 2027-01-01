<h1 align="center">
  <img src="docs/readme/neardrop.svg" width="100%" alt="NearDrop — Local sharing for Android and Windows">
</h1>

<p align="center">
  <strong>Send files, folders and clipboard content over Wi-Fi or a hotspot.</strong><br>
  No account, cloud storage or internet connection required for transfers.
</p>

<p align="center">
  <a href="https://github.com/akhilbehara999/neardrop/releases/tag/v0.6.0"><img alt="Version 0.6.0 preview" src="https://img.shields.io/badge/v0.6.0-preview-ff7949?style=flat-square"></a>
  <a href="https://github.com/akhilbehara999/neardrop/actions/workflows/verify.yml"><img alt="NearDrop build and test status" src="https://github.com/akhilbehara999/neardrop/actions/workflows/verify.yml/badge.svg?branch=main"></a>
</p>

## Download NearDrop 0.6.0

Install the same preview on both devices. For most phones, choose the **universal APK**.

| Platform | Download | Installation |
| :--- | :--- | :--- |
| Android 9+ | **[Universal APK ↓](https://github.com/akhilbehara999/neardrop/releases/download/v0.6.0/NearDrop-0.6.0-universal.apk)** · 3.5 MiB | Install NearDrop Preview on your phone. |
| Windows x64 | **[Setup EXE ↓](https://github.com/akhilbehara999/neardrop/releases/download/v0.6.0/NearDrop-0.6.0-Windows-x64-Setup.exe)** · 56.3 MiB | Includes Java and **Send with NearDrop** in File Explorer. |
| Windows x64 | **[Portable ZIP ↓](https://github.com/akhilbehara999/neardrop/releases/download/v0.6.0/NearDrop-0.6.0-Windows-x64.zip)** · 56.4 MiB | Extract the whole folder and open `NearDrop.cmd`. |

[Release notes and all files](https://github.com/akhilbehara999/neardrop/releases/tag/v0.6.0) · [SHA-256 checksums](https://github.com/akhilbehara999/neardrop/releases/download/v0.6.0/SHA256SUMS.txt) · [Source ZIP](https://github.com/akhilbehara999/neardrop/releases/download/v0.6.0/NearDrop-0.6.0-source.zip)

> [!IMPORTANT]
> **This is a preview.** Windows Setup is unsigned. Keep Windows security protections enabled. Android Preview has its own signing certificate and app storage. If you use the original Android app, export any private files you want to keep before uninstalling it.

<details>
<summary>Android downloads by processor</summary>

- [ARM64](https://github.com/akhilbehara999/neardrop/releases/download/v0.6.0/NearDrop-0.6.0-arm64-v8a.apk) for 64-bit ARM phones and tablets
- [ARMv7](https://github.com/akhilbehara999/neardrop/releases/download/v0.6.0/NearDrop-0.6.0-armeabi-v7a.apk) for 32-bit ARM devices
- [x86_64](https://github.com/akhilbehara999/neardrop/releases/download/v0.6.0/NearDrop-0.6.0-x86_64.apk) for compatible Intel or AMD devices and emulators

</details>

## Your first transfer

Connect both devices to the same Wi-Fi network, or connect one to the other's hotspot.

1. **Open Send** on the device with your files. It shows a QR invitation and a six-digit code.
2. **Open Receive** on the other device. Tap the sender on the radar and enter the six digits. You can also scan the sender's QR on Android or import its image on Windows.
3. **Compare the confirmation digits** on both screens. Approve the connection only if they match.
4. **Choose files or a folder** on the sender and start the transfer. The receiver reviews the list and approves it before the files move.

On Windows, look in the selected destination folder. On Android, open **Transfers** to find a received file, share it or save a copy.

## Inside NearDrop

These screenshots were rendered from the 0.6.0 app code. Select an image to see it at full size.

### Android

<p align="center">
  <a href="docs/screenshots/android-light-home.png"><img src="docs/screenshots/android-light-home.png" width="30%" alt="Android home in light mode with Send, Receive and Linked clipboard"></a>
  &nbsp;
  <a href="docs/screenshots/android-receive.png"><img src="docs/screenshots/android-receive.png" width="30%" alt="Receive radar with Scan sender QR and Enter sender code"></a>
  &nbsp;
  <a href="docs/screenshots/android-paired.png"><img src="docs/screenshots/android-paired.png" width="30%" alt="Paired sender choosing files, a folder or text to share"></a>
</p>

Start from the Android **Share** menu or add the **NearDrop Receive** tile to Quick Settings. Inside NearDrop, hold a queued file to choose a nearby receiver for the whole selection.

### Windows

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/desktop-send-dark.png">
  <img src="docs/screenshots/desktop-send.png" width="100%" alt="Windows Send page with a file drop area, nearby receivers and transfer controls">
</picture>

Drag files into **Send**, or right-click a file in Explorer and choose **Send with NearDrop**. On Windows 11, look under **Show more options**. Use <kbd>Ctrl</kbd> + <kbd>1</kbd> through <kbd>5</kbd> to switch pages.

<details>
<summary>More screenshots · Light and dark themes, radar and settings</summary>

| Windows · Send | Windows · Receive |
| :---: | :---: |
| [![Windows Send in dark mode](docs/screenshots/desktop-send-dark.png)](docs/screenshots/desktop-send-dark.png) | [![Windows Receive radar and save folder](docs/screenshots/desktop-receive.png)](docs/screenshots/desktop-receive.png) |

<p align="center">
  <img src="docs/screenshots/android-home.png" width="30%" alt="Android home in dark mode">
  &nbsp;
  <img src="docs/screenshots/android-light-receive.png" width="30%" alt="Android radar in light mode">
  &nbsp;
  <img src="docs/screenshots/android-settings.png" width="30%" alt="Android settings for transfers, visibility, previews and clipboard history">
</p>

[Windows Home](docs/screenshots/desktop-home.png) · [Light theme](docs/screenshots/desktop-send.png) · [Settings](docs/screenshots/desktop-settings.png) · [Dark settings](docs/screenshots/desktop-settings-dark.png)

</details>

## What's new in 0.6.0

- **Nearby discovery** refreshes sender invitations when the network changes while the pairing screen is open. Remember verified receivers for faster pairing next time.
- **Storage checks** estimate space before approval and check again as data arrives. Completed receipt records rotate so older transfers don't fill the resume cache.
- **Clipboard history** can keep up to 12 synced text items encrypted in memory. Pin a snippet, copy it again or clear the list. History is off by default and clears on exit.
- **Privacy controls** let you share a diagnostic summary without device names, addresses or file paths. Optional startup checks look for stable releases on GitHub at most once a day.
- **Navigation** adds Windows keyboard shortcuts and primary navigation labels in Hindi and Telugu.

## Link your clipboards

For a single message, choose **Share text or link**. For ongoing exchange, pair the devices, open **Linked clipboard** and approve sync on both ends. Copy new text, links or a screenshot on one device to replace the clipboard on the other.

Keep NearDrop open on Android. Leaving the page, switching apps or waiting five idle minutes ends sync. Disconnect before copying passwords or codes because sensitive-content filters can miss them.

<details>
<summary>Clipboard limits and history</summary>

Text and links can be up to 64 KiB. NearDrop preserves basic formatting and scales images to fit 1024 pixels, with a 2 MiB PNG limit. Sync never types or pastes into another app.

Enable **Keep synced text** in Settings. Disconnect sync to review saved items on Android Home or in Windows Settings. Turning the option off clears all entries, including pins.

</details>

## Troubleshooting

<details>
<summary>My other device doesn't appear</summary>

Keep Send and Receive open on the same local network. Check **Visible to nearby devices** in Settings. If discovery is blocked, try the sender QR. Guest Wi-Fi can prevent devices from communicating even when both have internet access. Try a personal hotspot or open the network check in Settings. Allow Windows firewall access only on a trusted private network.

</details>

<details>
<summary>A transfer stopped or the receiver ran out of space</summary>

Free space on the receiver and retry with the same source files and destination. NearDrop checks saved chunks before resuming. After a restart or receiver address change, pair again and approve the batch. Incomplete transfer records are retained for up to seven days.

</details>

<details>
<summary>How many files can I send? What happens to duplicates?</summary>

Each batch supports up to 100 files. Folders keep their relative paths, and empty directories are omitted. You can send to up to eight receivers, each with independent approval. Parallel mode can transfer several large files at once. When a different file has the same name, the receiver chooses **Rename**, **Skip** or **Replace**.

</details>

## Privacy and verification

NearDrop uses direct TLS connections and verifies chunks and completed files with SHA-256. The receiver approves each batch, including transfers from remembered devices. Optional sender previews can reveal thumbnails or text excerpts before approval. Keep pairing codes and QR images private.

The 0.6.0 test run verified **10,000 files in 100 batches** and a **1 GiB transfer** over local loopback. Physical Wi-Fi performance, device compatibility and independent security review remain open.

[Privacy guide](PRIVACY.md) · [Test results](docs/qa/results-0.6.0.md) · [Device checklist](docs/qa/release-0.6.0.md) · [Report an issue](https://github.com/akhilbehara999/neardrop/issues/new)

## For developers

The shared Java core handles discovery, pairing, transfer approval and recovery. [Blood](blood/) plans chunk sizes and validates resume offsets. Windows runs the compiled WebAssembly module through Chicory. Android ships native libraries for three architectures.

[Build and test guide](docs/development.md) · [Verification workflow](.github/workflows/verify.yml) · [Windows installer](desktop/installer/README.md) · [Third-party notices](licenses/)
