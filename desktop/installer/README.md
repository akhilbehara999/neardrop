# NearDrop Windows setup
Build a **native NSIS installer EXE** for the tested x64 portable package. The setup bootstrap and launcher are Unicode native Windows GUI PE32 executables; the bundled Java runtime is x64. No administrator privileges, Java installation, or network connection are required at installation time.

## Build
From the source root, after building the portable Windows directory:
```bash
desktop/installer/build-installer.sh desktop/build/NearDrop-0.6.0-Windows-x64 0.6.0 desktop/build/NearDrop-0.6.0-Windows-x64-Setup.exe
```
The builder needs Bash, Python 3/Pillow, curl, dpkg-deb, sha256sum, and Debian-compatible x86-64 Linux (Debian 13 was used for the verified build). It restores official pinned NSIS 3.11 and 7-Zip packages to an ignored local tools directory. Alternatively set `NEARDROP_NSIS_TOOLS` to an already restored directory. Package hashes were checked against Debian's signed archive index. The build validates the exact dependency JAR set and hashes against the repo manifest, pins all 315 runtime files, rejects extra package files, checks the application's JAR and x64 runtime metadata, converts existing approved app artwork into a Windows ICO, generates a launcher, builds the setup and uses 7-Zip to test and extract the finished EXE. Every packaged app file is compared with its original SHA-256 before the installer is released. The installer includes third-party license notices and the bundled runtime's original NOTICE/legal files.

## Installation
- Install for the current user at `%LOCALAPPDATA%\Programs\NearDrop`, with Start menu shortcuts and Installed Apps/uninstall registration.
- The installer refuses to overwrite a non-NearDrop folder. It checks the single-instance lock so running app processes cannot race installation while writing local state. Close all previous/portable app versions first.
- To send a file from Explorer, right-click it and choose **Send with NearDrop** (Windows 11 may put the command in “Show more options”). It accepts one file per invocation and queues it; no file is sent without pairing and explicit receiver consent. Subsequent requests join a running NearDrop window when idle. A direct example: `NearDrop.exe --share "C:\Users\you\Documents\My file.pdf"`.
- Uninstaller removes only the known installed program files, its own registry keys and shortcuts. It intentionally preserves transferred files, preferences/history and resumable local data in your user profile. To remove preferences separately, use app settings or delete the NearDrop data folder only when the app is closed.
- An installer built locally is **unsigned**. Windows SmartScreen may warn. Do not bypass an unexpected publisher/hash warning: compare the SHA-256 from the release and only install a package you trust. A production general-audience release should have trusted Authenticode signing or a Microsoft Store-distributed signed package (subject to Store requirements). No signing key, certificate purchase, driver or antivirus exception is bundled.

## Release gate — real Windows
The packaging test verifies the PE/NSIS archive and byte-exact payload; it does not execute Windows code. Before a stable release, test on Windows 10 and 11 (x64):
1. Fresh install under a non-admin user, check Start menu launch and no Java setup.
2. Right-click files with spaces, Unicode Telugu, ampersands and percent signs; confirm exactly the selected path is queued; launch a second Explorer request while app runs; no automatic transfer.
3. Re-open while an active transfer runs; verify the request is deferred until idle.
4. Try installer/uninstaller while NearDrop is running (must ask to close); close then install.
5. Test update/repair, uninstall, Start menu/context menu cleanup and confirm output files/receipts are preserved.
6. Test real LAN/hotspot, private firewall prompt and peer interoperability. Do not disable the firewall.
7. For later installer upgrades that remove or rename bundled files, uninstall the existing installer first to ensure its exact old manifest removes old files.

## Publisher signing

On a protected Windows release workstation with the Windows SDK and a trusted code-signing certificate in the current user certificate store, sign the verified installer using `./desktop/installer/Sign-Release.ps1 -Installer <setup-path> -Thumbprint <publisher-thumbprint>`. This contacts DigiCert for the timestamp. Verify the resulting installer on a clean Windows machine and generate the release digest after signing. The script does not publish the installer.
