NearDrop 0.6.0 • Windows x64
============================
Private local file transfer for Windows and Android. No account or Internet needed.

1. Extract this entire ZIP into one folder. Double-click NearDrop.cmd.
2. Connect both devices to the same Wi-Fi or phone/PC hotspot. No Internet needed.
   Windows Firewall may request Java access; allow Private networks only if trusted.
   Open Settings > Network setup guide for operating system shortcuts.
3. Open Send. On the other device open Receive, scan the sender QR on Android,
   or select the sender on the radar and enter their six digits. On Windows you
   can also import a sender QR image. Compare the confirmation digits.
4. Sender: choose/drop files, pair, then Start transfer. Receiver approves the
   exact file manifest. SHA-256 verifies each chunk and the final file.
5. Pause or interrupt a transfer as needed. Pending queue is saved locally.
   Pair again after a restart and retry unchanged files; receiver keeps verified
   partial data for up to 7 days. Different final files require an explicit Replace choice. A source that
   changed or moved must be selected again.
6. Transfers shows verified receipts; select to open a file or folder.
   Settings includes dark appearance and adaptive parallel sending (on by default for new installs).
   Parallel mode can use multiple streams for separate large files; speed varies
   according to actual network and storage.

Transfers stay local. Optional update checks contact GitHub. Temporary pairing codes hold credentials;
never publish them. No pairing credentials are saved in transfer history or queue.
Host protocol and desktop UI tests passed; actual Windows/Android devices,
Wi-Fi/hotspot interoperability and network-specific performance remain untested.
Bundled Windows x64 Temurin Java runtime licenses are in its runtime/ directory.

Ctrl+1 through Ctrl+5 switch pages. Clipboard history is optional and only
retains synced text in memory until exit or clearing. Turn sync off before
copying private data. Sensitive text filtering can miss secrets. Exported
diagnostics omit addresses, device names, file names and pairing codes.
